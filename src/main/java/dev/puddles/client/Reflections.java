package dev.puddles.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;
import org.joml.Vector3fc;

/**
 * Finds what a water surface would mirror: walks the reflected view ray through the block grid
 * and returns the colour of the first solid thing it meets (lit like the world there), or the
 * sky if it escapes. Cheap enough to run for every little patch of every nearby puddle.
 */
public final class Reflections {
	private static final int WATER = 0x2F5A9A;
	private static final BlockPos.MutableBlockPos POS = new BlockPos.MutableBlockPos();
	private static final BlockPos.MutableBlockPos LAST = new BlockPos.MutableBlockPos();

	private Reflections() {
	}

	/** RGB (0xRRGGBB) seen from (x,y,z) looking along (dx,dy,dz), up to maxDist blocks. */
	public static int sample(ClientLevel level, double x, double y, double z, double dx, double dy, double dz, double maxDist) {
		double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
		if (len < 1.0E-6) {
			return sky(dy);
		}
		dx /= len;
		dy /= len;
		dz /= len;

		int bx = (int) Math.floor(x);
		int by = (int) Math.floor(y);
		int bz = (int) Math.floor(z);
		int sx = dx > 0 ? 1 : -1;
		int sy = dy > 0 ? 1 : -1;
		int sz = dz > 0 ? 1 : -1;
		double tdx = dx == 0 ? Double.MAX_VALUE : Math.abs(1.0 / dx);
		double tdy = dy == 0 ? Double.MAX_VALUE : Math.abs(1.0 / dy);
		double tdz = dz == 0 ? Double.MAX_VALUE : Math.abs(1.0 / dz);
		double tx = dx == 0 ? Double.MAX_VALUE : (sx > 0 ? (bx + 1 - x) : (x - bx)) * tdx;
		double ty = dy == 0 ? Double.MAX_VALUE : (sy > 0 ? (by + 1 - y) : (y - by)) * tdy;
		double tz = dz == 0 ? Double.MAX_VALUE : (sz > 0 ? (bz + 1 - z) : (z - bz)) * tdz;

		LAST.set(bx, by, bz);
		int axis = 1;
		double t = 0.0;
		for (int step = 0; step < 64 && t < maxDist; step++) {
			LAST.set(bx, by, bz);
			if (tx < ty && tx < tz) {
				bx += sx;
				t = tx;
				tx += tdx;
				axis = 0;
			} else if (ty < tz) {
				by += sy;
				t = ty;
				ty += tdy;
				axis = 1;
			} else {
				bz += sz;
				t = tz;
				tz += tdz;
				axis = 2;
			}
			if (by < level.getMinY() || by > level.getMaxY()) {
				break;
			}
			POS.set(bx, by, bz);
			if (!level.isLoaded(POS)) {
				break;
			}
			BlockState state = level.getBlockState(POS);
			if (state.isAir()) {
				continue;
			}
			if (state.getFluidState().is(FluidTags.WATER)) {
				return lit(level, WATER, axis, sy);
			}
			// Plants, leaf litter, rails, glass-like things: look straight past them.
			if (state.getRenderShape() == RenderShape.INVISIBLE || state.getCollisionShape(level, POS).isEmpty()) {
				continue;
			}
			int colour = blockColour(level, state, axis == 1 && sy < 0);
			if (colour == 0) {
				continue;
			}
			return lit(level, colour, axis, sy);
		}
		return sky(dy);
	}

	private static int blockColour(ClientLevel level, BlockState state, boolean topFace) {
		if (state.is(BlockTags.LEAVES) || topFace) {
			BlockTintSource tint = Minecraft.getInstance().getBlockColors().getTintSource(state, 0);
			if (tint != null) {
				int c = tint.colorInWorld(state, level, POS) & 0xFFFFFF;
				return state.is(BlockTags.LEAVES) ? scale(c, 0.8F) : c;
			}
		}
		MapColor map = state.getMapColor(level, POS);
		return map == null ? 0 : map.col;
	}

	/** Shade a hit colour by the face it hit and the light in front of it. */
	private static int lit(ClientLevel level, int colour, int axis, int sy) {
		float face = axis == 1 ? (sy > 0 ? 0.5F : 1.0F) : (axis == 0 ? 0.6F : 0.8F);
		int skyLight = level.getBrightness(LightLayer.SKY, LAST);
		int blockLight = level.getBrightness(LightLayer.BLOCK, LAST);
		Vector3fc sky = Wetness.skyColor();
		float day = Math.clamp((sky.x() + sky.y() + sky.z()) / 3.0F / 0.55F, 0.08F, 1.0F);
		float light = Math.max(blockLight / 15.0F, skyLight / 15.0F * day);
		return scale(colour, face * (0.1F + 0.9F * light));
	}

	/** Sky colour, a little paler towards the horizon. */
	private static int sky(double dy) {
		Vector3fc s = Wetness.skyColor();
		float horizon = (float) (1.0 - Math.min(1.0, Math.abs(dy) * 1.5));
		float r = Math.min(1.0F, s.x() * 1.1F + 0.06F + 0.15F * horizon);
		float g = Math.min(1.0F, s.y() * 1.1F + 0.07F + 0.15F * horizon);
		float b = Math.min(1.0F, s.z() * 1.1F + 0.10F + 0.12F * horizon);
		return ((int) (r * 255) << 16) | ((int) (g * 255) << 8) | (int) (b * 255);
	}

	private static int scale(int c, float f) {
		int r = Math.min(255, (int) (((c >> 16) & 0xFF) * f));
		int g = Math.min(255, (int) (((c >> 8) & 0xFF) * f));
		int b = Math.min(255, (int) ((c & 0xFF) * f));
		return (r << 16) | (g << 8) | b;
	}
}
