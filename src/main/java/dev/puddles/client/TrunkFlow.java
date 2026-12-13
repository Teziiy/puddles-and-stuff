package dev.puddles.client;

import dev.puddles.client.particle.RunoffParticle;
import dev.puddles.client.particle.WetStreakParticle;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Stemflow: rain caught by a tree's canopy runs in through the leaves and down the trunk.
 *
 * Finds tree trunks around the player and, for each side of each trunk, the highest spot where
 * the bark is exposed (usually right where the trunk comes out under the leaves). Droplets keep
 * appearing there and run down the log sides to the ground.
 */
public final class TrunkFlow {
	private static final Direction[] HORIZONTAL = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};
	private static final RandomSource RANDOM = RandomSource.create();
	private static final int RANGE = 18;

	/** Where water comes out of the canopy onto one side of a trunk, and how many blocks of bark it runs down. */
	private record Face(BlockPos top, Direction dir, int length) {}

	private static final Long2ObjectMap<List<Face>> TRUNKS = new Long2ObjectOpenHashMap<>();
	private static ClientLevel lastLevel;
	private static int scanIndex;

	private TrunkFlow() {}

	public static void tick(Minecraft mc, ClientLevel level, float status) {
		if (level != lastLevel) {
			TRUNKS.clear();
			lastLevel = level;
		}
		BlockPos center = mc.player.blockPosition();

		// Re-scan the area bit by bit (about once a second).
		int side = RANGE * 2 + 1;
		int total = side * side;
		for (int i = 0; i < total / 20 + 1; i++) {
			scanIndex = (scanIndex + 1) % total;
			int idx = (int) ((scanIndex * 7919L) % total);
			scanColumn(level, center.getX() - RANGE + idx % side, center.getZ() - RANGE + idx / side);
		}
		if (scanIndex % 200 == 0) {
			TRUNKS.long2ObjectEntrySet().removeIf(e ->
				Math.abs(BlockPos.getX(e.getLongKey()) - center.getX()) > RANGE + 2 || Math.abs(BlockPos.getZ(e.getLongKey()) - center.getZ()) > RANGE + 2);
		}

		float wet = Wetness.get();
		if (wet < 0.02F || !PuddlesConfig.streaks) {
			return;
		}
		float rate = wet * status * (float) PuddlesConfig.dripRate;
		for (List<Face> faces : TRUNKS.values()) {
			for (Face f : faces) {
				// Droplets emerging from under the leaves, a steady trickle per side.
				if (RANDOM.nextFloat() < 0.025F * rate) {
					spawnDroplet(mc, level, f, f.top.getY() + 0.75 + RANDOM.nextDouble() * 0.2);
				}
				// Now and then one starts lower down the trunk too.
				if (f.length > 1 && RANDOM.nextFloat() < 0.008F * rate) {
					spawnDroplet(mc, level, f, f.top.getY() - RANDOM.nextInt(f.length) + 0.4 + RANDOM.nextDouble() * 0.5);
				}
				// Darker soaked trails down the bark.
				if (RANDOM.nextFloat() < 0.006F * rate) {
					int down = RANDOM.nextInt(f.length);
					BlockPos p = f.top.below(down);
					double along = (RANDOM.nextDouble() - 0.5) * 0.4;
					double out = 0.505 + RANDOM.nextDouble() * 0.004;
					double x = p.getX() + 0.5 + f.dir.getStepX() * out + f.dir.getStepZ() * along;
					double z = p.getZ() + 0.5 + f.dir.getStepZ() * out + f.dir.getStepX() * along;
					OwnParticles.addEffect(new RunoffParticle(level, x, p.getY() + 0.5, z, f.dir, RANDOM.nextInt(3)));
				}
			}
		}
	}

	private static void spawnDroplet(Minecraft mc, ClientLevel level, Face f, double y) {
		double along = (RANDOM.nextDouble() - 0.5) * 0.75;
		double out = 0.512 + RANDOM.nextDouble() * 0.004;
		double x = f.top.getX() + 0.5 + f.dir.getStepX() * out + f.dir.getStepZ() * along;
		double z = f.top.getZ() + 0.5 + f.dir.getStepZ() * out + f.dir.getStepX() * along;
		OwnParticles.addEffect(new WetStreakParticle(level, x, y, z, f.dir, RANDOM.nextInt(3)));
	}

	private static void scanColumn(ClientLevel level, int x, int z) {
		long key = BlockPos.asLong(x, 0, z);
		// Leaves don't count for this heightmap, so this is the top of the trunk itself.
		int topY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(x, topY, z);
		if (!level.hasChunkAt(pos) || !level.getBlockState(pos).is(BlockTags.LOGS) || !Wetness.rainyBiome(level, pos)) {
			TRUNKS.remove(key);
			return;
		}

		List<Face> faces = new ArrayList<>(4);
		for (Direction d : HORIZONTAL) {
			// Walk down the trunk: the first bark with open air in front is where the water comes out.
			BlockPos top = null;
			int length = 0;
			for (int y = topY; y > topY - 32; y--) {
				pos.set(x, y, z);
				BlockState state = level.getBlockState(pos);
				if (!state.is(BlockTags.LOGS)) {
					break;
				}
				BlockPos front = pos.relative(d);
				BlockState fs = level.getBlockState(front);
				// Open air in front, with nothing but leaves (or sky) over it: log pillars inside
				// houses and barns face a room with a roof, so no water runs there.
				boolean open = fs.getCollisionShape(level, front).isEmpty() && fs.getFluidState().isEmpty()
					&& WetSurfaceEffects.openAbove(level, front);
				if (open) {
					if (top == null) {
						top = pos.immutable();
					}
					length++;
				} else if (top != null) {
					break;
				}
			}
			if (top != null) {
				faces.add(new Face(top, d, length));
			}
		}
		if (faces.isEmpty()) {
			TRUNKS.remove(key);
		} else {
			TRUNKS.put(key, faces);
		}
	}
}
