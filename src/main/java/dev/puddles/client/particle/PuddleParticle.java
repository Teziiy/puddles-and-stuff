package dev.puddles.client.particle;

import dev.puddles.client.Wetness;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.Direction;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3fc;

/**
 * A flat puddle lying on the ground. It never moves; the {@link dev.puddles.client.PuddleManager}
 * owns it and removes it when the ground changes or the player walks away.
 *
 * "Reflection" is faked: the puddle is tinted with the current sky colour and gets brighter and
 * more opaque when seen at a grazing angle (a cheap Fresnel effect), which reads as a reflective
 * film of water without needing shaders.
 */
public class PuddleParticle extends SingleQuadParticle {
	private static final float FLAT = -Mth.HALF_PI;

	private final float baseSize;
	private final float threshold;
	private final float yaw;
	private final boolean edge;
	private final Direction edgeSide;
	private final boolean corner;
	private final Wetness.Surface surface;
	private final int tint;
	private float fill;
	/** Last footstep in this water: where, how hard, and how many ticks ago (big = settled). */
	private double impactX;
	private double impactZ;
	private float impactStrength;
	private int impactAge = 1000;
	/** Eases in over ~2 s after the puddle is created, so nothing pops into view. */
	private float appear;
	/** 0..1 how deep this puddle gets when full; about a third of the open puddles are deep. */
	private float deepness;

	/** Snow/sand only: about one open patch in four is a 3D mound; the rest stay flat. */
	private final boolean mound;
	/** Snow/sand mounds only: the 3D mound, built on first use. */
	private Pile pile;
	/** World size of one piece of a flat snow/sand patch that a foot can kick away (2 Minecraft pixels). */
	private static final float CELL = 0.125F;
	/** Flat snow/sand only, created on first trample: per cell 0 = still there, >0 = ticks until it fills back in. */
	private short[] holes;
	private int cells;
	/** Snow/sand only: the block whose texture the mound uses. */
	private final net.minecraft.world.level.block.state.BlockState pileBlock;

	public PuddleParticle(
		ClientLevel level, double x, double y, double z, TextureAtlasSprite sprite, float size, float threshold, float yaw, Direction edgeSide, boolean corner, Wetness.Surface surface, int tint
	) {
		super(level, x, y, z, sprite);
		this.baseSize = size;
		this.quadSize = size;
		this.threshold = threshold;
		this.yaw = yaw;
		this.corner = corner;
		this.surface = surface;
		this.tint = tint;
		this.edge = edgeSide != null || corner;
		this.edgeSide = edgeSide;
		this.hasPhysics = false;
		this.gravity = 0.0F;
		this.lifetime = Integer.MAX_VALUE;
		this.xd = this.yd = this.zd = 0.0;
		this.fill = targetFill();
		if (surface == Wetness.Surface.SNOW) {
			this.pileBlock = net.minecraft.world.level.block.Blocks.SNOW_BLOCK.defaultBlockState();
		} else if (surface == Wetness.Surface.SAND) {
			boolean red = level.getBlockState(net.minecraft.core.BlockPos.containing(x, y - 0.2, z)).is(net.minecraft.world.level.block.Blocks.RED_SAND);
			this.pileBlock = (red ? net.minecraft.world.level.block.Blocks.RED_SAND : net.minecraft.world.level.block.Blocks.SAND).defaultBlockState();
		} else {
			this.pileBlock = null;
		}
		this.mound = dev.puddles.client.PuddlesConfig.mounds && !this.edge && surface != Wetness.Surface.WATER
			&& Math.floorMod((int) Math.floor(x * 5.0) * 19349663 ^ (int) Math.floor(z * 5.0) * 83492791, 100) < Math.round(dev.puddles.client.PuddlesConfig.moundChance * 100.0);
		float h = Math.floorMod((int) Math.floor(x * 3.0) * 91815541 ^ (int) Math.floor(z * 3.0) * 35742549, 1000) / 1000.0F;
		float bigBonus = Math.clamp((size - 0.7F) / 2.0F, 0.0F, 1.0F) * 0.25F; // bigger puddles are more often deep
		boolean deep = !this.edge && surface == Wetness.Surface.WATER && h < 0.28F + bigBonus;
		this.deepness = deep ? 0.55F + 0.45F * (h / (0.28F + bigBonus)) : 0.12F;
		if (!this.edge && surface == Wetness.Surface.WATER) {
			// The bigger the puddle, the deeper its middle: big rain puddles are always properly deep.
			this.deepness = Math.max(this.deepness, Math.clamp((size - 0.9F) / 1.2F, 0.0F, 1.0F));
		}
	}

	/** How deep the water is right now, 0..1 (deep puddles only get deep once they've filled). */
	public float depth() {
		return this.deepness * this.fill;
	}

	private float targetFill() {
		return Math.clamp((Wetness.get() - this.threshold) / 0.25F, 0.0F, 1.0F);
	}

	@Override
	public void tick() {
		this.xo = this.x;
		this.yo = this.y;
		this.zo = this.z;
		this.age++;
		this.oRoll = this.roll;

		float target = targetFill();
		this.fill += Math.clamp((target - this.fill) * 0.04F, -0.004F, 0.004F);
		if (Math.abs(target - this.fill) < 0.002F) {
			this.fill = target;
		}
		this.impactAge++;
		this.appear = Math.min(1.0F, this.appear + 0.025F);

		// Kicked-away snow/sand only fills back in while it's still snowing / blowing.
		if (this.pile != null && Wetness.rain() > 0.2F) {
			this.pile.refill();
		}
		if (this.holes != null && Wetness.rain() > 0.2F) {
			for (int i = 0; i < this.holes.length; i++) {
				if (this.holes[i] > 0) {
					this.holes[i]--;
				}
			}
		}
	}

	/**
	 * Kick away the part of a snow/sand patch within radius of a foot.
	 * Returns how many pieces were removed (0 for water, or if nothing was left there).
	 */
	public int trample(double px, double pz, double radius) {
		if (this.surface == Wetness.Surface.WATER || this.fill < 0.15F) {
			return 0;
		}
		double dx = px - this.x;
		double dz = pz - this.z;
		double reach = this.baseSize * 1.42 + radius;
		if (dx * dx + dz * dz > reach * reach) {
			return 0;
		}
		if (this.mound) {
			return this.pile().trample(px, pz, radius, this.fill, this.random);
		}
		float size = this.getQuadSize(0.0F);
		if (this.holes == null) {
			this.cells = Math.max(4, Mth.ceil(2.0F * this.baseSize / CELL));
			this.holes = new short[this.cells * this.cells];
		}
		float cos = Mth.cos(this.yaw);
		float sin = Mth.sin(this.yaw);
		int n = this.cells;
		int removed = 0;
		double r2 = radius * radius;
		for (int j = 0; j < n; j++) {
			double ly = 1.0 - (j + 0.5) * 2.0 / n;
			for (int i = 0; i < n; i++) {
				int idx = j * n + i;
				if (this.holes[idx] != 0) {
					continue;
				}
				double lx = -1.0 + (i + 0.5) * 2.0 / n;
				double ex = (lx * cos - ly * sin) * size - dx;
				double ez = (-lx * sin - ly * cos) * size - dz;
				if (ex * ex + ez * ez < r2) {
					this.holes[idx] = (short) (400 + this.random.nextInt(400));
					removed++;
				}
			}
		}
		return removed;
	}

	private Pile pile() {
		if (this.pile == null) {
			this.pile = new Pile(this.x, this.z, this.baseSize, this.yaw, this.sprite.contents().name(), this.surface, this.pileBlock);
		}
		return this.pile;
	}

	/** A foot landing in the water at (px, pz): ripples run out from there in the shader. */
	public void impact(double px, double pz, float strength) {
		this.impactX = px;
		this.impactZ = pz;
		this.impactStrength = strength;
		this.impactAge = 0;
	}

	public float baseSize() {
		return this.baseSize;
	}

	/** Take over from the puddle this one replaces: same wetness, already faded in. */
	public void continueFrom(PuddleParticle old) {
		this.fill = old.fill;
		this.appear = 1.0F;
	}

	public float fill() {
		return this.fill;
	}

	public int tint() {
		return this.tint;
	}

	public Wetness.Surface surface() {
		return this.surface;
	}

	public boolean isEdge() {
		return this.edge;
	}

	public double x() {
		return this.x;
	}

	public double y() {
		return this.y;
	}

	public double z() {
		return this.z;
	}

	/** Whether a point (feet position) is standing in the wet part of this puddle. */
	public boolean contains(double px, double pz) {
		if (this.fill < 0.15F) {
			return false;
		}
		double dx = px - this.x;
		double dz = pz - this.z;
		float r = this.getQuadSize(0.0F);
		if (this.corner) {
			return false; // tiny piece; the bands next to it handle splashes
		}
		if (this.edge) {
			// Water is a strip along the wall side of the block, about 40% of the block deep.
			double along = dx * this.edgeSide.getStepX() + dz * this.edgeSide.getStepZ();
			double across = dx * this.edgeSide.getStepZ() - dz * this.edgeSide.getStepX();
			return along > r * 0.35 && along < r + 0.1 && Math.abs(across) < r;
		}
		return dx * dx + dz * dz < r * r * 0.7;
	}

	@Override
	public float getQuadSize(float partialTicks) {
		// Puddles start as a small wet spot and spread out as they fill (and shrink as they dry).
		float size = this.edge ? this.baseSize : this.baseSize * (0.2F + 0.8F * this.fill);
		return size;
	}

	@Override
	public void extract(QuadParticleRenderState state, Camera camera, float partialTicks) {
		if (this.fill < 0.01F) {
			return;
		}

		if (this.surface != Wetness.Surface.WATER) {
			if (this.mound) {
				// A few snow and sand patches build up as real 3D mounds that grow as they gather.
				this.pile().render(state, camera, Mth.lerp(partialTicks, this.yo, this.y), this.fill * this.shown(camera, partialTicks), this.getLightCoords(partialTicks));
				return;
			}
			if (this.surface == Wetness.Surface.SNOW) {
				this.setColor(1.0F, 1.0F, 1.0F);
				this.setAlpha(0.95F * this.fill * this.shown(camera, partialTicks));
			} else {
				this.setColor(((this.tint >> 16) & 0xFF) / 255.0F, ((this.tint >> 8) & 0xFF) / 255.0F, (this.tint & 0xFF) / 255.0F);
				this.setAlpha(0.9F * this.fill * this.shown(camera, partialTicks));
			}
			Quaternionf rotation = new Quaternionf().rotateY(this.yaw).rotateX(FLAT);
			if (this.holes == null) {
				this.extractRotatedQuad(state, camera, rotation, partialTicks);
			} else {
				this.extractWithHoles(state, camera, rotation, partialTicks);
			}
			return;
		}

		Vec3 cam = camera.position();
		double vx = this.x - cam.x();
		double vy = this.y - cam.y();
		double vz = this.z - cam.z();
		double len = Math.sqrt(vx * vx + vy * vy + vz * vz);
		// 0 looking straight down at the puddle, 1 looking across it at a low angle.
		float grazing = len < 1.0E-4 ? 0.0F : 1.0F - (float) Math.abs(vy / len);
		grazing = grazing * grazing;

		Quaternionf flat = new Quaternionf().rotateY(this.yaw).rotateX(FLAT);
		float spec0 = specular(vx, vy, vz, len);
		if (dev.puddles.client.WaterRenderer.active()) {
			// Real reflections are drawn by the water shader; it needs the sky colour for rays
			// that escape the screen, and how full the puddle is.
			Vector3fc sky = Wetness.skyColor();
			int skyColour = ARGB.colorFromFloat(
				Math.min(1.0F, this.fill),
				Math.min(1.0F, sky.x() * 1.1F + 0.08F), Math.min(1.0F, sky.y() * 1.1F + 0.09F), Math.min(1.0F, sky.z() * 1.1F + 0.12F)
			);
			float pt = partialTicks;
			dev.puddles.client.WaterRenderer.addQuad(
				flat, (float) (Mth.lerp(pt, this.xo, this.x) - cam.x()), (float) (Mth.lerp(pt, this.yo, this.y) - cam.y()), (float) (Mth.lerp(pt, this.zo, this.z) - cam.z()),
				this.getQuadSize(pt), this.getU0(), this.getU1(), this.getV0(), this.getV1(), this.fill * this.shown(camera, pt),
				(Math.floorMod((int) Math.floor(this.x * 7.0) * 73856093 ^ (int) Math.floor(this.z * 7.0) * 19349663, 256)) | ((this.edge ? 1 : 0) << 8) | (rainHere(pt) << 13) | (Math.round(this.depth() * 7.0F) << 17),
				(float) (this.impactX - cam.x()), (float) (this.impactZ - cam.z()), (this.impactAge + pt) / 20.0F, this.impactStrength
			);
			return;
		}

		Vector3fc sky = Wetness.skyColor();
		// Mostly a mirror of the sky, brightest at low viewing angles, never a dark smudge.
		float mix = 0.55F + 0.45F * grazing;
		float base = 0.45F;
		float r = Mth.lerp(mix, base, Math.min(1.0F, sky.x() * 1.3F + 0.18F));
		float g = Mth.lerp(mix, base + 0.03F, Math.min(1.0F, sky.y() * 1.3F + 0.20F));
		float b = Mth.lerp(mix, base + 0.08F, Math.min(1.0F, sky.z() * 1.3F + 0.25F));

		// Sun / moon reflection: bright when the mirrored view ray points at it.
		float spec = specular(vx, vy, vz, len);
		r = Mth.lerp(spec, r, 1.0F);
		g = Mth.lerp(spec, g, 1.0F);
		b = Mth.lerp(spec, b, 0.97F);
		this.setColor(r, g, b);
		this.setAlpha(Math.min(1.0F, (0.6F + 0.35F * grazing + 0.3F * spec) * this.fill));

		Quaternionf rotation = new Quaternionf().rotateY(this.yaw).rotateX(FLAT);
		this.extractRotatedQuad(state, camera, rotation, partialTicks);
	}

	/** How visible the puddle is: eased in after creation and faded out near the edge of the range. */
	private float shown(Camera camera, float partialTicks) {
		Vec3 cam = camera.position();
		double dx = this.x - cam.x();
		double dz = this.z - cam.z();
		double dist = Math.sqrt(dx * dx + dz * dz);
		float edge = (float) Math.clamp((dev.puddles.client.PuddlesConfig.radius - 1.0 - dist) / 8.0, 0.0, 1.0);
		float a = Math.min(1.0F, this.appear + 0.025F * partialTicks);
		a = a * a * (3.0F - 2.0F * a);
		return a * edge;
	}

	/** 0..15: how hard it's raining onto this water (0 under cover or in dry weather). */
	private int rainHere(float partialTicks) {
		float rain = this.level.getRainLevel(partialTicks);
		if (rain < 0.05F || !this.level.canSeeSky(net.minecraft.core.BlockPos.containing(this.x, this.y + 0.5, this.z))) {
			return 0;
		}
		return Math.clamp(Math.round(rain * 15.0F), 1, 15);
	}

	/** 0..1 glare from the sun/moon reflected in a flat water surface seen along (vx, vy, vz). */
	public static float specular(double vx, double vy, double vz, double len) {
		if (len < 1.0E-4) {
			return 0.0F;
		}
		org.joml.Vector3fc l = Wetness.lightDir();
		// Mirror the view ray in the water's surface (normal straight up).
		double d = (vx * l.x() - vy * l.y() + vz * l.z()) / len;
		if (d <= 0.0) {
			return 0.0F;
		}
		double tight = Math.pow(d, 48.0); // the glint itself
		double soft = Math.pow(d, 6.0) * 0.35; // broad sheen around it
		return (float) Math.min(1.0, (tight + soft) * Wetness.lightStrength());
	}

	/** Draw the patch as a grid of small pieces, leaving out the ones that were kicked away. */
	private void extractWithHoles(QuadParticleRenderState state, Camera camera, Quaternionf rotation, float partialTicks) {
		int color = ARGB.colorFromFloat(this.alpha, this.rCol, this.gCol, this.bCol);
		Vec3 cam = camera.position();
		float px = (float) (Mth.lerp(partialTicks, this.xo, this.x) - cam.x());
		float py = (float) (Mth.lerp(partialTicks, this.yo, this.y) - cam.y());
		float pz = (float) (Mth.lerp(partialTicks, this.zo, this.z) - cam.z());
		int n = this.cells;
		int light = this.getLightCoords(partialTicks);
		float size = this.getQuadSize(partialTicks);
		float cellSize = size / n;
		float cos = Mth.cos(this.yaw);
		float sin = Mth.sin(this.yaw);
		float u0 = this.getU0();
		float u1 = this.getU1();
		float v0 = this.getV0();
		float v1 = this.getV1();
		for (int j = 0; j < n; j++) {
			float ly = 1.0F - (j + 0.5F) * 2.0F / n;
			float cv0 = Mth.lerp((float) j / n, v0, v1);
			float cv1 = Mth.lerp((float) (j + 1) / n, v0, v1);
			for (int i = 0; i < n; i++) {
				if (this.holes[j * n + i] != 0) {
					continue;
				}
				float lx = -1.0F + (i + 0.5F) * 2.0F / n;
				float wx = (lx * cos - ly * sin) * size;
				float wz = (-lx * sin - ly * cos) * size;
				state.add(
					this.getLayer(), px + wx, py, pz + wz, rotation.x, rotation.y, rotation.z, rotation.w, cellSize,
					Mth.lerp((float) i / n, u0, u1), Mth.lerp((float) (i + 1) / n, u0, u1), cv0, cv1, color, light
				);
			}
		}
	}

	@Override
	protected SingleQuadParticle.Layer getLayer() {
		return SingleQuadParticle.Layer.TRANSLUCENT;
	}
}
