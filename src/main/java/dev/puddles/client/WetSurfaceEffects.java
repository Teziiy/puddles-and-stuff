package dev.puddles.client;

import dev.puddles.client.particle.RunoffParticle;
import dev.puddles.client.particle.WetStreakParticle;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * While it rains and for a while after: water dripping off leaves and the edges of roofs and
 * ledges, wet trails and droplets running down walls, leaf canopies and (especially) tree trunks.
 *
 * Only real full blocks count as surfaces: plants, leaf litter, flowers, slabs, fences etc. never
 * get streaks or drip off their edges.
 */
public final class WetSurfaceEffects {
	private static final Direction[] HORIZONTAL = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};
	private static final RandomSource RANDOM = RandomSource.create();
	private static final int RANGE = 16;

	private WetSurfaceEffects() {}

	public static void tick(Minecraft mc, ClientLevel level) {
		float status = switch (mc.options.particles().get()) {
			case ALL -> 1.0F;
			case DECREASED -> 0.45F;
			case MINIMAL -> 0.1F;
		};
		TrunkFlow.tick(mc, level, status);

		float wet = Wetness.get();
		if (wet < 0.02F || (!PuddlesConfig.drips && !PuddlesConfig.streaks)) {
			return;
		}
		int attempts = (int) (90 * PuddlesConfig.dripRate * status);
		BlockPos origin = mc.player.blockPosition();
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

		for (int i = 0; i < attempts; i++) {
			// Pick a column, then a height between the ground and the top of whatever stands there
			// (trunk, canopy, building), so samples land on above-ground stuff instead of air or stone.
			int x = origin.getX() + RANDOM.nextInt(RANGE * 2 + 1) - RANGE;
			int z = origin.getZ() + RANDOM.nextInt(RANGE * 2 + 1) - RANGE;
			int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) - 1;
			int low = Math.max(top - 16, origin.getY() - 12);
			if (top < low) {
				continue;
			}
			pos.set(x, low + RANDOM.nextInt(top - low + 1), z);

			BlockState state = level.getBlockState(pos);
			if (state.isAir()) {
				continue;
			}
			if (PuddlesConfig.drips) {
				tryDrip(level, pos, state, wet);
			}
			if (PuddlesConfig.streaks) {
				tryStreak(mc, level, pos, state, wet);
			}
		}
	}

	/** A proper full block (stone, planks, logs, dirt...), not plants, leaf litter, slabs or leaves. */
	public static boolean isSurfaceBlock(ClientLevel level, BlockPos pos, BlockState state) {
		return !state.is(BlockTags.LEAVES) && state.isCollisionShapeFullBlock(level, pos);
	}

	/** No solid roof above this block (leaves don't count: rain gets through a canopy). */
	private static boolean openAbove(ClientLevel level, BlockPos pos) {
		return level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, pos.getX(), pos.getZ()) <= pos.getY() + 1;
	}

	private static boolean isOpen(ClientLevel level, BlockPos pos) {
		BlockState s = level.getBlockState(pos);
		return s.getCollisionShape(level, pos).isEmpty() && s.getFluidState().isEmpty();
	}

	private static void tryDrip(ClientLevel level, BlockPos pos, BlockState state, float wet) {
		BlockPos below = pos.below();
		boolean overhang = isOpen(level, below);

		if (state.is(BlockTags.LEAVES)) {
			if (!overhang) {
				return;
			}
			// Canopies keep dripping long after the rain stops.
			if (RANDOM.nextFloat() < 0.25F * wet && openAbove(level, pos)) {
				Wetness.Surface s = Wetness.surface(level, pos);
				if (s != Wetness.Surface.SAND) {
					// Rainy canopies drip; snowy ones shed little clumps of snow.
					level.addParticle(fallFor(s, level, pos), pos.getX() + RANDOM.nextDouble(), pos.getY() - 0.05, pos.getZ() + RANDOM.nextDouble(), 0, 0, 0);
				}
			}
			return;
		}

		// Eaves and ledges: a full block that gets rained on, with an open side for water to run off.
		if (RANDOM.nextFloat() >= 0.6F * wet || !isSurfaceBlock(level, pos, state) || !openAbove(level, pos)) {
			return;
		}
		Direction d = HORIZONTAL[RANDOM.nextInt(4)];
		if (!isOpen(level, pos.relative(d))) {
			return;
		}
		Wetness.Surface s = Wetness.surface(level, pos);
		// Water drips off the edge; in snowy/dry biomes snow or sand trickles off it now and then.
		if (s != Wetness.Surface.WATER && RANDOM.nextFloat() > 0.35F) {
			return;
		}
		double along = 0.1 + RANDOM.nextDouble() * 0.8;
		double x;
		double z;
		double y;
		if (overhang) {
			// An eave: water collects along the underside of the edge and drips from there.
			x = pos.getX() + (d.getStepX() != 0 ? 0.5 + d.getStepX() * 0.42 : along);
			z = pos.getZ() + (d.getStepZ() != 0 ? 0.5 + d.getStepZ() * 0.42 : along);
			y = pos.getY() - 0.05;
		} else {
			// A roof edge over a wall: water runs over the lip and falls just outside the wall.
			if (!isOpen(level, pos.relative(d).below())) {
				return;
			}
			x = pos.getX() + (d.getStepX() != 0 ? 0.5 + d.getStepX() * 0.56 : along);
			z = pos.getZ() + (d.getStepZ() != 0 ? 0.5 + d.getStepZ() * 0.56 : along);
			y = pos.getY() + 0.02;
		}
		level.addParticle(fallFor(s, level, pos), x, y, z, 0, 0, 0);
		if (s == Wetness.Surface.WATER) {
			// Where it lands in a puddle, each drop makes its own little ring.
			int landY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Mth.floor(x), Mth.floor(z));
			double fall = y - landY;
			if (fall > 0.5 && PuddleManager.inWater(x, landY + 0.05, z)) {
				WaterRenderer.scheduleImpact(x, z, 0.3F, 40 + (int) Math.sqrt(fall * 35.0));
			}
		}
	}

	/** What falls off leaves and ledges in this kind of biome. */
	private static ParticleOptions fallFor(Wetness.Surface s, ClientLevel level, BlockPos pos) {
		return switch (s) {
			case WATER -> ParticleTypes.DRIPPING_WATER;
			case SNOW -> new BlockParticleOption(ParticleTypes.FALLING_DUST, Blocks.SNOW_BLOCK.defaultBlockState());
			case SAND -> new BlockParticleOption(ParticleTypes.FALLING_DUST, redSandNear(level, pos) ? Blocks.RED_SAND.defaultBlockState() : Blocks.SAND.defaultBlockState());
		};
	}

	private static boolean redSandNear(ClientLevel level, BlockPos pos) {
		BlockPos ground = new BlockPos(pos.getX(), level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, pos.getX(), pos.getZ()) - 1, pos.getZ());
		BlockState g = level.getBlockState(ground);
		return g.is(Blocks.RED_SAND) || g.is(Blocks.RED_SANDSTONE) || g.is(BlockTags.TERRACOTTA);
	}

	private static void tryStreak(Minecraft mc, ClientLevel level, BlockPos pos, BlockState state, float wet) {
		// Every real surface: full blocks, tree trunks and the sides of leaf canopies.
		boolean leaves = state.is(BlockTags.LEAVES);
		if (!leaves && !isSurfaceBlock(level, pos, state)) {
			return;
		}
		boolean trunk = state.is(BlockTags.LOGS);
		if (RANDOM.nextFloat() >= (trunk ? 0.25F : leaves ? 0.35F : 0.3F) * wet) {
			return;
		}

		int start = RANDOM.nextInt(4);
		for (int k = 0; k < 4; k++) {
			Direction d = HORIZONTAL[(start + k) % 4];
			BlockPos front = pos.relative(d);
			if (!isOpen(level, front)) {
				continue;
			}
			// Trunks: water runs down the bark under the canopy ("stemflow").
			// Other blocks: wet if rain falls in front of the face, or the top is rained on and runs down.
			boolean wetFace = openAbove(level, front) || (!trunk && !leaves && level.canSeeSky(pos.above()));
			if (!wetFace || !Wetness.rainyBiome(level, pos)) {
				continue;
			}

			double out = 0.505 + RANDOM.nextDouble() * 0.006;
			// Glossy runoff trails on walls and bark; leaves just get droplets.
			if (!leaves && RANDOM.nextFloat() < 0.3F) {
				double along = (RANDOM.nextDouble() - 0.5) * 0.4;
				double x = pos.getX() + 0.5 + d.getStepX() * out + d.getStepZ() * along;
				double z = pos.getZ() + 0.5 + d.getStepZ() * out + d.getStepX() * along;
				OwnParticles.addEffect(new RunoffParticle(level, x, pos.getY() + 0.5, z, d, RANDOM.nextInt(3)));
			} else {
				double along = (RANDOM.nextDouble() - 0.5) * 0.75;
				double x = pos.getX() + 0.5 + d.getStepX() * (out + 0.004) + d.getStepZ() * along;
				double z = pos.getZ() + 0.5 + d.getStepZ() * (out + 0.004) + d.getStepX() * along;
				double y = pos.getY() + 0.55 + RANDOM.nextDouble() * 0.4;
				OwnParticles.addEffect(new WetStreakParticle(level, x, y, z, d, RANDOM.nextInt(3)));
			}
			return;
		}
	}
}
