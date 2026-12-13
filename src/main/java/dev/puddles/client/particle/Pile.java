package dev.puddles.client.particle;

import com.mojang.blaze3d.platform.NativeImage;
import dev.puddles.client.Wetness;
import it.unimi.dsi.fastutil.longs.Long2ShortMap;
import it.unimi.dsi.fastutil.longs.Long2ShortOpenHashMap;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/**
 * A snow or sand patch built as a real 3D mound: a field of little columns, each two texture
 * pixels wide, using the block's own texture, like a tiny piece of voxel terrain. The patch's
 * shape texture decides where the mound is and how high it rises; feet press trenches into it
 * and push the snow/sand up into a rim along the sides.
 */
final class Pile {
	/** Column width: two Minecraft texture pixels. */
	static final float CELL = 0.125F;
	/** Height steps: half a texture pixel. */
	private static final float UNIT = 1.0F / 32.0F;

	private static final Quaternionf TOP = new Quaternionf().rotateX(-Mth.HALF_PI);
	private static final Quaternionf FACE_PZ = new Quaternionf();
	private static final Quaternionf FACE_NZ = new Quaternionf().rotateY(Mth.PI);
	private static final Quaternionf FACE_PX = new Quaternionf().rotateY(Mth.HALF_PI);
	private static final Quaternionf FACE_NX = new Quaternionf().rotateY(-Mth.HALF_PI);

	/** Shape textures' alpha, read once from the resource files: {width, height, alpha...}. */
	private static final Map<Identifier, float[]> SHAPES = new HashMap<>();

	private final int ix0;
	private final int iz0;
	private final int nx;
	private final int nz;
	/** 0..~1.2: how high the mound rises over each column, before fill and trampling. */
	private final float[] base;
	private final int[] heights;
	private final boolean[] trench;
	private final float maxHeight;
	private final TextureAtlasSprite blockSprite;
	/** Columns feet have pressed down: key -> ticks of snowfall/wind until it fills back in. */
	private final Long2ShortOpenHashMap pressed = new Long2ShortOpenHashMap();

	Pile(double cx, double cz, float size, float yaw, Identifier shapeId, Wetness.Surface surface, BlockState block) {
		this.maxHeight = (surface == Wetness.Surface.SNOW ? 0.14F : 0.09F) * (float) dev.puddles.client.PuddlesConfig.moundHeight;
		size *= 0.6F; // small mounds, not big heaps
		this.blockSprite = Minecraft.getInstance().getModelManager().getBlockStateModelSet().getParticleMaterial(block).sprite();
		float reach = size * 1.415F + CELL;
		this.ix0 = Mth.floor((cx - reach) / CELL);
		this.iz0 = Mth.floor((cz - reach) / CELL);
		this.nx = Mth.floor((cx + reach) / CELL) - this.ix0 + 1;
		this.nz = Mth.floor((cz + reach) / CELL) - this.iz0 + 1;
		this.base = new float[this.nx * this.nz];
		this.heights = new int[this.nx * this.nz];
		this.trench = new boolean[this.nx * this.nz];

		float[] shape = shape(shapeId);
		float cos = Mth.cos(yaw);
		float sin = Mth.sin(yaw);
		for (int j = 0; j < this.nz; j++) {
			for (int i = 0; i < this.nx; i++) {
				double wx = (this.ix0 + i + 0.5) * CELL;
				double wz = (this.iz0 + j + 0.5) * CELL;
				// World offset -> the patch's own (rotated) quad coordinates, -1..1.
				float a = (float) ((wx - cx) / size);
				float b = (float) ((wz - cz) / size);
				float lx = a * cos - b * sin;
				float ly = -a * sin - b * cos;
				if (Math.abs(lx) >= 1.0F || Math.abs(ly) >= 1.0F) {
					continue;
				}
				float alpha = sample(shape, (lx + 1.0F) * 0.5F, (1.0F - ly) * 0.5F);
				float body = smoothstep(0.04F, 0.8F, alpha);
				if (body <= 0.0F) {
					continue;
				}
				// Lumpy, never a perfect dome: broad swells plus a little grain per column.
				float lump = 0.75F + 0.45F * noise((float) wx * 1.6F, (float) wz * 1.6F) + 0.12F * hash((int) Math.floor(wx / CELL), (int) Math.floor(wz / CELL));
				this.base[j * this.nx + i] = (float) Math.pow(body, 0.85) * lump;
			}
		}
	}

	/** Press the columns within radius of a foot. Returns how many were pressed (for the puff of snow/sand). */
	int trample(double px, double pz, double radius, float scale, RandomSource random) {
		int count = 0;
		int a0 = Mth.floor((px - radius) / CELL);
		int a1 = Mth.floor((px + radius) / CELL);
		int b0 = Mth.floor((pz - radius) / CELL);
		int b1 = Mth.floor((pz + radius) / CELL);
		double r2 = radius * radius;
		for (int iz = b0; iz <= b1; iz++) {
			for (int ix = a0; ix <= a1; ix++) {
				int i = ix - this.ix0;
				int j = iz - this.iz0;
				if (i < 0 || j < 0 || i >= this.nx || j >= this.nz) {
					continue;
				}
				double dx = (ix + 0.5) * CELL - px;
				double dz = (iz + 0.5) * CELL - pz;
				if (dx * dx + dz * dz > r2 || this.base[j * this.nx + i] * this.maxHeight * scale < UNIT) {
					continue;
				}
				long key = key(ix, iz);
				if (!this.pressed.containsKey(key)) {
					count++;
				}
				this.pressed.put(key, (short) (400 + random.nextInt(400)));
			}
		}
		return count;
	}

	/** While it's snowing / blowing, pressed columns slowly fill back in. */
	void refill() {
		var it = this.pressed.long2ShortEntrySet().fastIterator();
		while (it.hasNext()) {
			Long2ShortMap.Entry e = it.next();
			short left = (short) (e.getShortValue() - 1);
			if (left <= 0) {
				it.remove();
			} else {
				e.setValue(left);
			}
		}
	}

	/** Draw the mound. scale 0..1 grows it (how much snow/sand has gathered, and fade-in). */
	void render(QuadParticleRenderState state, Camera camera, double groundY, float scale, int light) {
		int n = this.nx * this.nz;
		float top = this.maxHeight * scale / UNIT;
		boolean anyPressed = !this.pressed.isEmpty();
		for (int idx = 0; idx < n; idx++) {
			int h = (int) (this.base[idx] * top);
			boolean down = false;
			if (anyPressed && h > 0) {
				int i = idx % this.nx;
				int j = idx / this.nx;
				if (this.pressed.containsKey(key(this.ix0 + i, this.iz0 + j))) {
					h = h >= 3 ? 1 : 0; // packed down to a thin layer
					down = true;
				}
			}
			this.heights[idx] = h;
			this.trench[idx] = down;
		}
		if (anyPressed) {
			// The pushed-aside snow/sand heaps up along the sides of the trench.
			for (int j = 0; j < this.nz; j++) {
				for (int i = 0; i < this.nx; i++) {
					int idx = j * this.nx + i;
					if (this.trench[idx] || this.heights[idx] <= 0) {
						continue;
					}
					if ((i > 0 && this.trench[idx - 1]) || (i < this.nx - 1 && this.trench[idx + 1])
						|| (j > 0 && this.trench[idx - this.nx]) || (j < this.nz - 1 && this.trench[idx + this.nx])) {
						this.heights[idx] += 2;
					}
				}
			}
		}

		Vec3 cam = camera.position();
		SingleQuadParticle.Layer layer = SingleQuadParticle.Layer.bySprite(this.blockSprite);
		float half = CELL * 0.5F;
		int topColor = ARGB.colorFromFloat(1.0F, 1.0F, 1.0F, 1.0F);
		int sideZ = ARGB.colorFromFloat(1.0F, 0.8F, 0.8F, 0.8F);
		int sideX = ARGB.colorFromFloat(1.0F, 0.62F, 0.62F, 0.62F);
		TextureAtlasSprite s = this.blockSprite;
		for (int j = 0; j < this.nz; j++) {
			for (int i = 0; i < this.nx; i++) {
				int h = this.heights[j * this.nx + i];
				if (h <= 0) {
					continue;
				}
				int ix = this.ix0 + i;
				int iz = this.iz0 + j;
				float fu = Mth.positiveModulo(ix * CELL, 1.0F);
				float fv = Mth.positiveModulo(iz * CELL, 1.0F);
				float u0 = s.getU(fu);
				float u1 = s.getU(fu + CELL);
				float v0 = s.getV(fv);
				float v1 = s.getV(fv + CELL);
				float x = (float) ((ix + 0.5) * CELL - cam.x());
				float z = (float) ((iz + 0.5) * CELL - cam.z());
				float y = (float) (groundY - cam.y()) + h * UNIT;
				add(state, layer, x, y, z, TOP, half, u0, u1, v0, v1, topColor, light);

				this.sides(state, layer, x, y, z + half, FACE_PZ, h, this.at(i, j + 1), half, u0, u1, v0, v1, sideZ, light);
				this.sides(state, layer, x, y, z - half, FACE_NZ, h, this.at(i, j - 1), half, u0, u1, v0, v1, sideZ, light);
				this.sides(state, layer, x + half, y, z, FACE_PX, h, this.at(i + 1, j), half, u0, u1, v0, v1, sideX, light);
				this.sides(state, layer, x - half, y, z, FACE_NX, h, this.at(i - 1, j), half, u0, u1, v0, v1, sideX, light);
			}
		}
	}

	/** The exposed side of a column above its lower neighbour, as stacked square faces. */
	private void sides(
		QuadParticleRenderState state, SingleQuadParticle.Layer layer, float x, float yTop, float z, Quaternionf face,
		int h, int neighbour, float half, float u0, float u1, float v0, float v1, int color, int light
	) {
		if (neighbour >= h) {
			return;
		}
		float floor = yTop - (h - neighbour) * UNIT;
		for (float t = yTop; t > floor + 1.0E-4F; t -= CELL) {
			add(state, layer, x, t - half, z, face, half, u0, u1, v0, v1, color, light);
		}
	}

	private int at(int i, int j) {
		if (i < 0 || j < 0 || i >= this.nx || j >= this.nz) {
			return 0;
		}
		return this.heights[j * this.nx + i];
	}

	private static void add(
		QuadParticleRenderState state, SingleQuadParticle.Layer layer, float x, float y, float z, Quaternionf q, float half,
		float u0, float u1, float v0, float v1, int color, int light
	) {
		state.add(layer, x, y, z, q.x, q.y, q.z, q.w, half, u0, u1, v0, v1, color, light);
	}

	private static long key(int ix, int iz) {
		return ((long) ix << 32) ^ (iz & 0xFFFFFFFFL);
	}

	private static float smoothstep(float a, float b, float x) {
		float t = Math.clamp((x - a) / (b - a), 0.0F, 1.0F);
		return t * t * (3.0F - 2.0F * t);
	}

	private static float hash(int x, int z) {
		int h = x * 374761393 + z * 668265263;
		h = (h ^ (h >>> 13)) * 1274126177;
		return ((h ^ (h >>> 16)) & 0xFFFF) / 65535.0F;
	}

	private static float noise(float x, float z) {
		int x0 = Mth.floor(x);
		int z0 = Mth.floor(z);
		float tx = x - x0;
		float tz = z - z0;
		tx = tx * tx * (3.0F - 2.0F * tx);
		tz = tz * tz * (3.0F - 2.0F * tz);
		float a = Mth.lerp(tx, hash(x0, z0), hash(x0 + 1, z0));
		float b = Mth.lerp(tx, hash(x0, z0 + 1), hash(x0 + 1, z0 + 1));
		return Mth.lerp(tz, a, b);
	}

	private static float sample(float[] shape, float u, float v) {
		int w = (int) shape[0];
		int h = (int) shape[1];
		float fx = u * w - 0.5F;
		float fy = v * h - 0.5F;
		int x0 = Mth.floor(fx);
		int y0 = Mth.floor(fy);
		float tx = fx - x0;
		float ty = fy - y0;
		float a = Mth.lerp(tx, texel(shape, w, h, x0, y0), texel(shape, w, h, x0 + 1, y0));
		float b = Mth.lerp(tx, texel(shape, w, h, x0, y0 + 1), texel(shape, w, h, x0 + 1, y0 + 1));
		return Mth.lerp(ty, a, b);
	}

	private static float texel(float[] shape, int w, int h, int x, int y) {
		if (x < 0 || y < 0 || x >= w || y >= h) {
			return 0.0F;
		}
		return shape[2 + y * w + x];
	}

	private static float[] shape(Identifier id) {
		return SHAPES.computeIfAbsent(id, k -> {
			String path = k.getPath().startsWith("particle/") ? k.getPath() : "particle/" + k.getPath();
			Identifier file = Identifier.fromNamespaceAndPath(k.getNamespace(), "textures/" + path + ".png");
			try (InputStream in = Minecraft.getInstance().getResourceManager().open(file); NativeImage img = NativeImage.read(in)) {
				int w = img.getWidth();
				int h = img.getHeight();
				float[] out = new float[2 + w * h];
				out[0] = w;
				out[1] = h;
				for (int y = 0; y < h; y++) {
					for (int x = 0; x < w; x++) {
						out[2 + y * w + x] = ((img.getPixel(x, y) >>> 24) & 0xFF) / 255.0F;
					}
				}
				return out;
			} catch (Exception e) {
				return new float[] {1, 1, 0};
			}
		});
	}
}
