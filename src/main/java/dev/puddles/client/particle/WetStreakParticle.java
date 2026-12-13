package dev.puddles.client.particle;

import dev.puddles.client.Sprites;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Quaternionf;

/**
 * A water droplet stuck flat on the side of a block (wall, tree trunk...), creeping down it in
 * little stop-and-go runs. When it runs off the bottom of an overhang it falls as a real drip.
 */
public class WetStreakParticle extends SingleQuadParticle {
	private final Direction face;
	private final float yaw;
	private final float speed;
	private final float wobblePhase;
	private final float fullSize;
	private int pause;
	private int run;
	/** Height of the last wet-trail piece laid down (NaN until the drop first moves). */
	private double trailY = Double.NaN;
	/** What the bead mirrors (0xRRGGBB), or -1 before the first trace. */
	private int reflection = -1;

	public WetStreakParticle(ClientLevel level, double x, double y, double z, Direction face, int variant) {
		super(level, x, y, z, Sprites.droplet(variant));
		this.face = face;
		// Rotate the quad's +Z normal so it faces out of the wall.
		this.yaw = (float) Math.atan2(face.getStepX(), face.getStepZ());
		// Small: the drop itself ends up about one Minecraft pixel across.
		this.fullSize = 0.075F + this.random.nextFloat() * 0.03F;
		this.quadSize = this.fullSize * 0.5F;
		this.speed = 0.03F + this.random.nextFloat() * 0.04F;
		// Starts by clinging in place while it swells.
		this.pause = 15 + this.random.nextInt(40);
		this.wobblePhase = this.random.nextFloat() * 6.28F;
		this.hasPhysics = false;
		this.gravity = 0.0F;
		this.xd = this.yd = this.zd = 0.0;
		this.lifetime = 120 + this.random.nextInt(140);
		this.alpha = 0.0F;
	}

	@Override
	public void tick() {
		this.xo = this.x;
		this.yo = this.y;
		this.zo = this.z;
		if (this.age++ >= this.lifetime) {
			this.remove();
			return;
		}

		// Fade in, hold, fade out; swell up to full size.
		float fadeIn = Math.min(1.0F, this.age / 8.0F);
		float fadeOut = Math.min(1.0F, (this.lifetime - this.age) / 20.0F);
		this.alpha = fadeIn * fadeOut;
		if (this.quadSize < this.fullSize) {
			this.quadSize = Math.min(this.fullSize, this.quadSize + this.fullSize * 0.02F);
		}

		// A bead on a wall mirrors what's in front of the wall.
		if ((this.age + this.wobblePhase * 10) % 5 < 1) {
			net.minecraft.world.phys.Vec3 cam = net.minecraft.client.Minecraft.getInstance().gameRenderer.mainCamera().position();
			double vx = this.x - cam.x();
			double vy = this.y - cam.y();
			double vz = this.z - cam.z();
			if (vx * vx + vy * vy + vz * vz < 400.0) {
				double nx = this.face.getStepX();
				double nz = this.face.getStepZ();
				double d = vx * nx + vz * nz;
				this.reflection = dev.puddles.client.Reflections.sample(
					this.level, this.x + nx * 0.05, this.y, this.z + nz * 0.05, vx - 2 * d * nx, vy, vz - 2 * d * nz, 16.0
				);
			}
		}

		// Real drops cling, swell, then suddenly run a short way and stop again.
		if (this.pause > 0) {
			this.pause--;
			return;
		}
		if (this.run <= 0) {
			this.run = 3 + this.random.nextInt(10);
		}
		if (--this.run <= 0) {
			this.pause = 15 + this.random.nextInt(45);
		}

		double ny = this.y - this.speed;
		// Sideways wiggle along the wall.
		double side = Mth.sin(this.age * 0.5F + this.wobblePhase) * 0.004;
		double nx = this.x + side * this.face.getStepZ();
		double nz = this.z + side * this.face.getStepX();

		// The block the droplet is stuck to, at the new height.
		BlockPos wall = BlockPos.containing(nx - this.face.getStepX() * 0.05, ny, nz - this.face.getStepZ() * 0.05);
		BlockPos front = wall.relative(this.face);
		BlockState wallState = this.level.getBlockState(wall);
		BlockState frontState = this.level.getBlockState(front);
		// Keeps running down any full block below: leaves onto more leaves, leaves onto a log, down the trunk...
		boolean wallContinues = wallState.isCollisionShapeFullBlock(this.level, wall);
		boolean frontOpen = frontState.getCollisionShape(this.level, front).isEmpty() && frontState.getFluidState().isEmpty();

		if (!wallContinues || !frontOpen) {
			if (!wallContinues && frontOpen && wallState.getCollisionShape(this.level, wall).isEmpty()) {
				// Ran off the bottom of a ledge: let it drip.
				this.level.addParticle(ParticleTypes.DRIPPING_WATER, this.x, this.y - 0.02, this.z, 0.0, 0.0, 0.0);
			}
			this.remove();
			return;
		}
		layTrail(nx, ny, nz);
		this.x = nx;
		this.y = ny;
		this.z = nz;
	}

	/** Leave a continuous dark wet line along the path the drop just ran. */
	private void layTrail(double nx, double ny, double nz) {
		// The bead sits a little below the quad's centre; the trail follows the bead.
		double beadOffset = this.quadSize * 0.3;
		double fromY = this.y - beadOffset;
		double toY = ny - beadOffset;
		if (Double.isNaN(this.trailY)) {
			this.trailY = fromY;
		}
		double inX = -this.face.getStepX() * 0.003;
		double inZ = -this.face.getStepZ() * 0.003;
		float strength = 0.6F + this.quadSize * 4.0F;
		while (this.trailY - toY >= WetTrailParticle.HALF_HEIGHT) {
			this.trailY -= WetTrailParticle.HALF_HEIGHT;
			double t = (fromY - this.trailY) / Math.max(1.0E-6, fromY - toY);
			double px = this.x + (nx - this.x) * t + inX;
			double pz = this.z + (nz - this.z) * t + inZ;
			dev.puddles.client.OwnParticles.addEffect(new WetTrailParticle(this.level, px, this.trailY, pz, this.face, Math.min(1.0F, strength)));
		}
	}

	@Override
	public void extract(QuadParticleRenderState state, Camera camera, float partialTicks) {
		if (this.alpha < 0.01F) {
			return;
		}
		// Water beads mirror their surroundings (or the sky until the first trace).
		float r, g, b;
		if (this.reflection >= 0) {
			r = ((this.reflection >> 16) & 0xFF) / 255.0F;
			g = ((this.reflection >> 8) & 0xFF) / 255.0F;
			b = (this.reflection & 0xFF) / 255.0F;
		} else {
			org.joml.Vector3fc sky = dev.puddles.client.Wetness.skyColor();
			r = sky.x();
			g = sky.y();
			b = sky.z();
		}
		this.setColor(Math.min(1.0F, 0.45F + r * 0.75F), Math.min(1.0F, 0.47F + g * 0.75F), Math.min(1.0F, 0.5F + b * 0.75F));
		Quaternionf rotation = new Quaternionf().rotateY(this.yaw);
		this.extractRotatedQuad(state, camera, rotation, partialTicks);
	}

	@Override
	protected SingleQuadParticle.Layer getLayer() {
		return SingleQuadParticle.Layer.TRANSLUCENT;
	}
}
