package dev.puddles.client;

import dev.puddles.client.particle.PuddleParticle;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Decides where puddles go and keeps one particle alive per puddle near the player.
 *
 * Placement is deterministic (hashed from the block position), so the same dips fill up every
 * time it rains and puddles don't jump around as you walk. Two kinds:
 *  - random puddles: small to medium blobs on open ground, sparse.
 *  - edge puddles: half puddles where water collects at the base of walls and trunks and along
 *    the drip line just outside roofs, ledges and tree canopies.
 */
public final class PuddleManager {
	private static final int SLOTS = 9; // 0 = random puddle, 1..4 = edge band per side, 5..8 = outside-corner pieces
	private static final Direction[] HORIZONTAL = {Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST};

	private static final Long2ObjectMap<PuddleParticle[]> COLUMNS = new Long2ObjectOpenHashMap<>();
	private static final RandomSource RANDOM = RandomSource.create();
	private static ClientLevel lastLevel;
	private static int scanIndex;
	private static int dryTicks;
	private static int tickCounter;
	private static double liftCache;
	private static Wetness.Surface surfaceCache = Wetness.Surface.WATER;
	private static int sandTint;

	private PuddleManager() {}

	public static void tick(Minecraft mc, ClientLevel level) {
		if (level != lastLevel) {
			// The particle engine already dropped every particle when the level changed.
			COLUMNS.clear();
			lastLevel = level;
		}
		tickCounter++;

		if (Wetness.get() <= 0.0F) {
			if (++dryTicks > 100 && !COLUMNS.isEmpty()) {
				clear();
			}
			return;
		}
		dryTicks = 0;

		if (!PuddlesConfig.randomPuddles && !PuddlesConfig.edgePuddles) {
			return;
		}

		BlockPos center = mc.player.blockPosition();
		int r = PuddlesConfig.radius;
		int side = r * 2 + 1;
		int total = side * side;
		int perTick = Math.max(32, total / 20); // whole area re-checked about once a second

		// Blocks broken or placed since last tick: reshape every puddle that could reach them now.
		int handled = 0;
		while (!CHANGED.isEmpty() && handled++ < 8) {
			long changed = CHANGED.dequeueLong();
			int cx = BlockPos.getX(changed);
			int cz = BlockPos.getZ(changed);
			for (int dx = -4; dx <= 4; dx++) {
				for (int dz = -4; dz <= 4; dz++) {
					scanColumn(mc, level, cx + dx, cz + dz);
				}
			}
		}

		for (int i = 0; i < perTick; i++) {
			scanIndex = (scanIndex + 1) % total;
			// Walk the square with a stride that's coprime with its size, so the sweep looks scattered.
			int idx = (int) ((scanIndex * 7919L) % total);
			int x = center.getX() - r + idx % side;
			int z = center.getZ() - r + idx / side;
			scanColumn(mc, level, x, z);
		}

		if (tickCounter % 20 == 0) {
			dropFarColumns(center, r + 3);
		}

		splashes(mc, level);
	}

	private static final it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue CHANGED = new it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue();

	/** Called when a block changes on the client; the puddles near it are rechecked next tick. */
	public static void blockChanged(BlockPos pos) {
		if (CHANGED.size() < 64) {
			CHANGED.enqueue(BlockPos.asLong(pos.getX(), 0, pos.getZ()));
		}
	}

	public static void clear() {
		for (PuddleParticle[] slots : COLUMNS.values()) {
			for (PuddleParticle p : slots) {
				if (p != null) {
					p.remove();
				}
			}
		}
		COLUMNS.clear();
	}

	// ---------------------------------------------------------------- placement

	private static void scanColumn(Minecraft mc, ClientLevel level, int x, int z) {
		long key = BlockPos.asLong(x, 0, z);
		int topY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
		BlockPos ground = new BlockPos(x, topY - 1, z);

		PuddleParticle[] existing = COLUMNS.get(key);
		if (!level.hasChunkAt(ground) || topY <= level.getMinY()) {
			if (existing != null) {
				removeSlots(existing);
				COLUMNS.remove(key);
			}
			return;
		}

		double groundTop = groundTop(level, ground);
		boolean valid = !Double.isNaN(groundTop);
		liftCache = valid ? lift(level, groundTop, x, z) : 0.016;
		surfaceCache = valid ? Wetness.surface(level, ground.above()) : Wetness.Surface.WATER;
		sandTint = surfaceCache == Wetness.Surface.SAND ? sandColour(level.getBlockState(ground)) : 0;

		PuddleParticle[] slots = existing != null ? existing : new PuddleParticle[SLOTS];
		boolean any = false;

		// Slot 0: random puddle.
		Spec spec = null;
		boolean random = unit(x, z, 1) < PuddlesConfig.puddleDensity && !outranked(x, z);
		boolean dripLine = !random && surfaceCache == Wetness.Surface.WATER && underDripLine(level, x, z, topY);
		if (valid && PuddlesConfig.randomPuddles && (random || dripLine)) {
			spec = randomSpec(level, x, z, topY, groundTop);
			if (spec != null && dripLine) {
				// Water dripping off the roof edge above keeps a small puddle here, and it fills first.
				spec = new Spec(spec.x(), spec.y(), spec.z(), Math.min(spec.size(), 0.6F), spec.threshold() * 0.4F, spec.yaw(), spec.sprite(), spec.edge(), spec.corner());
			}
		}
		any |= apply(mc, level, slots, 0, spec);

		// Slots 1..4: a band of water along each side of this tile that touches a wall.
		boolean[] wallAt = new boolean[4];
		for (int i = 0; i < HORIZONTAL.length; i++) {
			wallAt[i] = isWall(level, x + HORIZONTAL[i].getStepX(), topY, z + HORIZONTAL[i].getStepZ());
			spec = valid && PuddlesConfig.edgePuddles && wallAt[i] ? edgeSpec(x, z, groundTop, HORIZONTAL[i]) : null;
			any |= apply(mc, level, slots, i + 1, spec);
		}

		// Slots 5..8: outside corners. A wall diagonally next to us with open ground on both sides of
		// it: the bands running along its two faces meet here, so round them off with a corner piece.
		for (int i = 0; i < CORNERS.length; i++) {
			int[] c = CORNERS[i];
			spec = null;
			if (valid && PuddlesConfig.edgePuddles && !wallAt[c[2]] && !wallAt[c[3]] && isWall(level, x + c[0], topY, z + c[1])
				&& sameGround(level, x + c[0], z, topY, groundTop) && sameGround(level, x, z + c[1], topY, groundTop)) {
				spec = cornerSpec(x, z, groundTop, c[4] * Mth.HALF_PI, i);
			}
			any |= apply(mc, level, slots, 5 + i, spec);
		}

		if (any) {
			if (existing == null) {
				COLUMNS.put(key, slots);
			}
		} else if (existing != null) {
			COLUMNS.remove(key);
		}
	}

	private record Spec(double x, double y, double z, float size, float threshold, float yaw, int sprite, Direction edge, boolean corner) {}

	/** dx, dz of the diagonal wall, the HORIZONTAL indices (N, S, W, E) of our two sides facing it, and the yaw in quarter turns. */
	private static final int[][] CORNERS = {
		{1, -1, 3, 0, 0}, // north-east: walls checked east and north
		{-1, -1, 2, 0, 1}, // north-west
		{-1, 1, 2, 1, 2}, // south-west
		{1, 1, 3, 1, -1} // south-east
	};

	/** Edge water fills in everywhere at once, so the bands stay connected while they grow. */
	private static final float EDGE_THRESHOLD = 0.06F;

	/**
	 * A real full block (wall, step, trunk) standing on solid ground at this level.
	 * Never plants, leaf litter, slabs or leaves.
	 */
	private static boolean isWall(ClientLevel level, int x, int y, int z) {
		BlockPos pos = new BlockPos(x, y, z);
		if (!WetSurfaceEffects.isSurfaceBlock(level, pos, level.getBlockState(pos))) {
			return false;
		}
		BlockPos below = pos.below();
		return WetSurfaceEffects.isSurfaceBlock(level, below, level.getBlockState(below));
	}

	private static boolean sameGround(ClientLevel level, int x, int z, int topY, double groundTop) {
		return level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) == topY && groundTop(level, new BlockPos(x, topY - 1, z)) == groundTop;
	}

	private static final int SAND_RED = 0xC26A2E;
	private static final int SAND_PALE = 0xDBCFA0;

	/** Sand drifts take the colour of the local sand: red in badlands, pale yellow elsewhere. */
	private static int sandColour(BlockState ground) {
		boolean red = ground.is(Blocks.RED_SAND) || ground.is(Blocks.RED_SANDSTONE) || ground.is(BlockTags.TERRACOTTA);
		return red ? SAND_RED : SAND_PALE;
	}

	/** Puddles go just under leaf litter (which floats 1/64 above the ground) so the litter shows on top. */
	private static double lift(ClientLevel level, double groundTop, int x, int z) {
		BlockPos above = new BlockPos(x, (int) Math.floor(groundTop + 0.01), z);
		return level.getBlockState(above).is(Blocks.LEAF_LITTER) ? 0.006 : 0.016;
	}

	/** Largest a random puddle can be, as a half-size in blocks (see randomSpec). */
	private static float maxSize(int x, int z) {
		float u = unit(x, z, 2);
		return (0.7F + 1.8F * u * (float) Math.sqrt(u)) * (float) PuddlesConfig.puddleSize; // ~1.5 blocks across, up to ~5 for a few
	}

	/**
	 * Puddles must never overlap (where they do, the edge of one shows through the other). If another
	 * random puddle could reach this one, only the higher-ranked of the two is kept.
	 */
	private static boolean outranked(int x, int z) {
		float mine = maxSize(x, z);
		float rank = unit(x, z, 9);
		int reach = (int) Math.ceil(5.0 * PuddlesConfig.puddleSize + 1.0); // far enough for two of the biggest puddles
		for (int dx = -reach; dx <= reach; dx++) {
			for (int dz = -reach; dz <= reach; dz++) {
				if ((dx == 0 && dz == 0) || unit(x + dx, z + dz, 1) >= PuddlesConfig.puddleDensity) {
					continue;
				}
				// Puddles can drift up to ~0.4 off their tile centre: keep a safe gap.
				double gap = mine + maxSize(x + dx, z + dz) + 0.8;
				if (dx * dx + dz * dz < gap * gap && unit(x + dx, z + dz, 9) > rank) {
					return true;
				}
			}
		}
		return false;
	}

	/**
	 * Open ground right beside an overhanging roof: rain running off the roof edge drips here.
	 * Only about half such spots get a puddle, so the drip line reads as a row of separate pools.
	 */
	private static boolean underDripLine(ClientLevel level, int x, int z, int topY) {
		if (unit(x, z, 12) > 0.5F) {
			return false;
		}
		for (Direction d : HORIZONTAL) {
			int nx = x + d.getStepX();
			int nz = z + d.getStepZ();
			int nTop = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, nx, nz);
			if (nTop >= topY + 2 && !isWall(level, nx, topY, nz)) {
				return true; // a roof above the next column, with open space under it at ground level
			}
		}
		return false;
	}

	private static Spec randomSpec(ClientLevel level, int x, int z, int topY, double groundTop) {
		float size = maxSize(x, z);

		// Grow outwards ring by ring until something gets in the way: a wall (whose edge band we
		// must not overlap) or ground at a different height. The puddle stops short of it.
		int rings = (int) Math.ceil(size) + 1;
		for (int r = 1; r <= rings && size > 0.5F; r++) {
			boolean wall = false;
			boolean uneven = false;
			for (int dx = -r; dx <= r; dx++) {
				for (int dz = -r; dz <= r; dz++) {
					if (Math.max(Math.abs(dx), Math.abs(dz)) != r) {
						continue;
					}
					if (isWall(level, x + dx, topY, z + dz)) {
						wall = true;
					} else if (!uneven) {
						int nTop = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x + dx, z + dz);
						uneven = nTop != topY || groundTop(level, new BlockPos(x + dx, topY - 1, z + dz)) != groundTop;
					}
				}
			}
			if (wall && r == 1) {
				return null; // right next to a wall: that tile already has its edge band
			}
			if (wall || uneven) {
				size = Math.max(0.5F, Math.min(size, r - (wall ? 0.75F : 0.55F)));
			}
		}

		double cx = x + 0.5;
		double cz = z + 0.5;
		if (size <= 0.48F) {
			double room = (0.5 - size) * 1.6;
			cx += (unit(x, z, 3) - 0.5) * room;
			cz += (unit(x, z, 4) - 0.5) * room;
		}
		// Some puddles form as soon as it rains, the rest one by one as the ground soaks.
		float t = unit(x, z, 5);
		float threshold = t < 0.16F ? 0.01F + t * 0.2F : 0.06F + 0.8F * (t - 0.16F) / 0.84F;
		float yaw = unit(x, z, 6) * Mth.TWO_PI;
		double y = groundTop + lift(level, groundTop, x, z) + 0.004 + unit(x, z, 7) * 0.003;
		return new Spec(cx, y, cz, size, threshold, yaw, (int) (unit(x, z, 8) * 1000), null, false);
	}

	private static Spec edgeSpec(int x, int z, double groundTop, Direction d) {
		// The quad is centred on this tile; the band in the texture hugs its top edge, which is turned
		// to lie against the wall. Every variant has the same depth at both ends, so bands join up.
		float yaw = (float) Math.atan2(-d.getStepX(), -d.getStepZ());
		double y = groundTop + liftCache + d.ordinal() * 0.0006;
		return new Spec(x + 0.5, y, z + 0.5, 0.5F, EDGE_THRESHOLD, yaw, (int) (unit(x, z, 30 + d.ordinal()) * 1000), d, false);
	}

	private static Spec cornerSpec(int x, int z, double groundTop, float yaw, int i) {
		double y = groundTop + liftCache + 0.0028 + i * 0.0003;
		return new Spec(x + 0.5, y, z + 0.5, 0.5F, EDGE_THRESHOLD, yaw, (int) (unit(x, z, 40 + i) * 1000), null, true);
	}

	/** Returns true if the slot holds a puddle afterwards. */
	private static boolean apply(Minecraft mc, ClientLevel level, PuddleParticle[] slots, int slot, Spec spec) {
		PuddleParticle current = slots[slot];
		if (spec == null) {
			if (current != null) {
				current.remove();
				slots[slot] = null;
			}
			return false;
		}
		if (current != null && current.isAlive() && Math.abs(current.y() - spec.y) < 1.0E-3 && current.surface() == surfaceCache
			&& Math.abs(current.baseSize() - spec.size) < 1.0E-3 && Math.abs(current.x() - spec.x) < 1.0E-3 && Math.abs(current.z() - spec.z) < 1.0E-3) {
			return true;
		}
		// The ground around it changed (a block broken or placed): reshape it to fit, keeping how
		// full it was so it doesn't flicker or start over.
		PuddleParticle previous = current != null && current.isAlive() && current.surface() == surfaceCache ? current : null;
		if (current != null) {
			current.remove();
		}
		PuddleParticle p = new PuddleParticle(
			level,
			spec.x,
			spec.y,
			spec.z,
			spec.corner ? Sprites.corner(surfaceCache, spec.sprite) : spec.edge != null ? Sprites.edge(surfaceCache, spec.sprite) : Sprites.puddle(surfaceCache, spec.sprite),
			spec.size,
			spec.threshold,
			spec.yaw,
			spec.edge,
			spec.corner,
			surfaceCache,
			sandTint
		);
		if (previous != null) {
			p.continueFrom(previous);
		}
		if (!OwnParticles.addPuddle(p)) {
			slots[slot] = null;
			return false;
		}
		slots[slot] = p;
		return true;
	}

	/** Height of the top surface water can sit on, or NaN if puddles can't form here. */
	private static double groundTop(ClientLevel level, BlockPos pos) {
		BlockState state = level.getBlockState(pos);
		if (!state.getFluidState().isEmpty() || state.is(BlockTags.LEAVES)) {
			return Double.NaN;
		}
		// Only real blocks: full cubes, plus paths and farmland (slightly sunken, puddles look great there).
		boolean support = state.isCollisionShapeFullBlock(level, pos) || state.is(Blocks.DIRT_PATH) || state.is(Blocks.FARMLAND);
		if (!support) {
			return Double.NaN;
		}
		BlockPos above = pos.above();
		BlockState aboveState = level.getBlockState(above);
		// Open air, short grass or leaf litter (the puddle goes underneath it). Not under flowers, carpets, snow...
		// A thin snow cover: sit on top of the snow.
		if (aboveState.is(Blocks.SNOW) && aboveState.getValue(SnowLayerBlock.LAYERS) < 8) {
			return above.getY() + aboveState.getValue(SnowLayerBlock.LAYERS) * 0.125;
		}
		// Open air or plants (grass, flowers, leaf litter... the puddle sits underneath them).
		if (!aboveState.getCollisionShape(level, above).isEmpty() || !aboveState.getFluidState().isEmpty()) {
			return Double.NaN;
		}
		return pos.getY() + state.getCollisionShape(level, pos).max(Direction.Axis.Y);
	}

	private static void removeSlots(PuddleParticle[] slots) {
		for (PuddleParticle p : slots) {
			if (p != null) {
				p.remove();
			}
		}
	}

	private static void dropFarColumns(BlockPos center, int keep) {
		ObjectIterator<Long2ObjectMap.Entry<PuddleParticle[]>> it = COLUMNS.long2ObjectEntrySet().iterator();
		while (it.hasNext()) {
			Long2ObjectMap.Entry<PuddleParticle[]> e = it.next();
			long key = e.getLongKey();
			if (Math.abs(BlockPos.getX(key) - center.getX()) > keep || Math.abs(BlockPos.getZ(key) - center.getZ()) > keep) {
				removeSlots(e.getValue());
				it.remove();
			}
		}
	}

	// ---------------------------------------------------------------- reactions

	/** Anything walking through a puddle makes it ripple and splash. */
	private static void splashes(Minecraft mc, ClientLevel level) {
		AABB area = mc.player.getBoundingBox().inflate(20.0, 6.0, 20.0);
		List<LivingEntity> entities = level.getEntitiesOfClass(LivingEntity.class, area, e -> !e.isSpectator());
		for (LivingEntity e : entities) {
			// Remember how fast things fall, so a landing in the water can splash accordingly.
			if (!e.onGround()) {
				FALL_SPEED.put(e, (float) Math.max(0.0, e.yo - e.getY()));
				continue;
			}
			Float fell = FALL_SPEED.remove(e);
			if (fell != null && fell > 0.15F) {
				land(mc, level, e, fell);
			}
			double vx = e.getX() - e.xo;
			double vz = e.getZ() - e.zo;
			double speed = Math.sqrt(vx * vx + vz * vz);
			if (speed < 0.02) {
				continue;
			}
			int interval = e.isSprinting() ? 4 : 6;
			boolean step = (e.tickCount + e.getId()) % interval == 0;

			// Snow and sand: feet carve a path through the patch.
			trampled = null;
			int removed = trampleAround(e.getX(), e.getY(), e.getZ(), Math.max(0.16, e.getBbWidth() * 0.38));
			if (removed > 0) {
				kickUp(mc, level, e, trampled, removed, vx, vz, step);
			}

			PuddleParticle puddle = puddleAt(e.getX(), e.getY(), e.getZ());
			if (puddle == null || puddle.surface() != Wetness.Surface.WATER) {
				continue;
			}
			// Each stride sends out its own wave; earlier ones keep running alongside it.
			if (step) {
				WaterRenderer.impact(e.getX(), e.getZ(), e.isSprinting() ? 1.0F : 0.75F);
			}
		}
	}

	private static PuddleParticle trampled;
	private static final java.util.Map<LivingEntity, Float> FALL_SPEED = new java.util.WeakHashMap<>();

	/** Jumping or falling into a puddle: a big wave across it. */
	private static void land(Minecraft mc, ClientLevel level, LivingEntity e, float fallSpeed) {
		PuddleParticle puddle = puddleAt(e.getX(), e.getY(), e.getZ());
		if (puddle == null || puddle.surface() != Wetness.Surface.WATER) {
			return;
		}
		float depth = puddle.depth();
		float force = Math.min(1.0F, fallSpeed * 1.6F) * (0.5F + depth);
		WaterRenderer.impact(e.getX(), e.getZ(), Math.min(1.0F, 0.6F + force * 0.4F));
	}

	/** Kick away snow/sand under an entity's feet from every patch there. Returns pieces removed. */
	private static int trampleAround(double x, double y, double z, double radius) {
		int bx = Mth.floor(x);
		int bz = Mth.floor(z);
		int total = 0;
		for (int dx = -1; dx <= 1; dx++) {
			for (int dz = -1; dz <= 1; dz++) {
				PuddleParticle[] slots = COLUMNS.get(BlockPos.asLong(bx + dx, 0, bz + dz));
				if (slots == null) {
					continue;
				}
				for (PuddleParticle p : slots) {
					if (p != null && p.isAlive() && p.surface() != Wetness.Surface.WATER && Math.abs(y - p.y()) < 0.3) {
						int n = p.trample(x, z, radius);
						if (n > 0) {
							total += n;
							trampled = p;
						}
					}
				}
			}
		}
		return total;
	}

	/** The kicked-away snow/sand flies up as a little puff, with a soft crunch now and then. */
	private static void kickUp(Minecraft mc, ClientLevel level, LivingEntity e, PuddleParticle patch, int removed, double vx, double vz, boolean step) {
		boolean snow = patch.surface() == Wetness.Surface.SNOW;
		BlockState material = snow
			? Blocks.SNOW_BLOCK.defaultBlockState()
			: (patch.tint() == SAND_RED ? Blocks.RED_SAND.defaultBlockState() : Blocks.SAND.defaultBlockState());
		double y = patch.y() + 0.03;
		BlockParticleOption puff = new BlockParticleOption(ParticleTypes.BLOCK, material);
		int count = Math.min(10, 1 + removed / 2 + (e.isSprinting() ? 2 : 0));
		for (int i = 0; i < count; i++) {
			level.addParticle(
				puff,
				e.getX() + (RANDOM.nextDouble() - 0.5) * e.getBbWidth(),
				y,
				e.getZ() + (RANDOM.nextDouble() - 0.5) * e.getBbWidth(),
				vx * 2.0 + (RANDOM.nextDouble() - 0.5) * 0.05,
				0.1 + RANDOM.nextDouble() * 0.1,
				vz * 2.0 + (RANDOM.nextDouble() - 0.5) * 0.05
			);
		}
	}

	/**
	 * The biggest open-ground puddles of the given surface near (x, z), largest first, each as {x, y, z, size}.
	 * Used by the gallery capture to aim the camera.
	 */
	public static List<double[]> biggestPuddles(double x, double z, double maxDist, Wetness.Surface surface, int count) {
		java.util.ArrayList<double[]> found = new java.util.ArrayList<>();
		for (PuddleParticle[] slots : COLUMNS.values()) {
			PuddleParticle p = slots[0];
			if (p == null || !p.isAlive() || p.surface() != surface) {
				continue;
			}
			double dx = p.x() - x;
			double dz = p.z() - z;
			if (dx * dx + dz * dz <= maxDist * maxDist) {
				found.add(new double[] {p.x(), p.y(), p.z(), p.baseSize()});
			}
		}
		found.sort((a, b) -> Double.compare(b[3], a[3]));
		return found.size() > count ? new java.util.ArrayList<>(found.subList(0, count)) : found;
	}

	/** Whether (x, y, z) is standing in a water puddle (used to keep stray particles off it). */
	public static boolean inWater(double x, double y, double z) {
		PuddleParticle p = puddleAt(x, y, z);
		return p != null && p.surface() == Wetness.Surface.WATER;
	}

	private static PuddleParticle puddleAt(double x, double y, double z) {
		int bx = Mth.floor(x);
		int bz = Mth.floor(z);
		for (int dx = -1; dx <= 1; dx++) {
			for (int dz = -1; dz <= 1; dz++) {
				PuddleParticle[] slots = COLUMNS.get(BlockPos.asLong(bx + dx, 0, bz + dz));
				if (slots == null) {
					continue;
				}
				for (PuddleParticle p : slots) {
					if (p != null && p.isAlive() && Math.abs(y - p.y()) < 0.3 && p.contains(x, z)) {
						return p;
					}
				}
			}
		}
		return null;
	}

	// ---------------------------------------------------------------- hashing

	/** Stable pseudo-random value in [0, 1) for a column and a salt. */
	static float unit(int x, int z, int salt) {
		long h = x * 0x9E3779B97F4A7C15L ^ z * 0xC2B2AE3D27D4EB4FL ^ salt * 0x165667B19E3779F9L;
		h ^= h >>> 33;
		h *= 0xFF51AFD7ED558CCDL;
		h ^= h >>> 33;
		h *= 0xC4CEB9FE1A85EC53L;
		h ^= h >>> 33;
		return (h >>> 40) / (float) (1L << 24);
	}
}
