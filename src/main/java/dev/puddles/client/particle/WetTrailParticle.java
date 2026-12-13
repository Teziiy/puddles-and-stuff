package dev.puddles.client.particle;

import dev.puddles.client.Sprites;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import net.minecraft.core.Direction;
import org.joml.Quaternionf;

/**
 * One short piece of the dark wet line a droplet leaves behind on a wall, trunk or leaf.
 * Droplets lay these down half a piece apart, so they join into one continuous trail that
 * slowly dries out (fades) after the drop has passed.
 */
public class WetTrailParticle extends SingleQuadParticle {
	/** Half the height of one piece; droplets lay a new piece every HALF_HEIGHT of travel. */
	public static final float HALF_HEIGHT = 0.03F;

	private final float yaw;
	private final float maxAlpha;

	public WetTrailParticle(ClientLevel level, double x, double y, double z, Direction face, float strength) {
		super(level, x, y, z, Sprites.trail());
		this.yaw = (float) Math.atan2(face.getStepX(), face.getStepZ());
		this.quadSize = HALF_HEIGHT;
		this.hasPhysics = false;
		this.gravity = 0.0F;
		this.xd = this.yd = this.zd = 0.0;
		this.lifetime = 140 + this.random.nextInt(60);
		this.maxAlpha = 0.75F * strength;
		this.alpha = this.maxAlpha;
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
		// Stays dark for a bit, then dries out.
		float t = (float) this.age / this.lifetime;
		this.alpha = t < 0.35F ? this.maxAlpha : this.maxAlpha * (1.0F - (t - 0.35F) / 0.65F);
	}

	@Override
	public void extract(QuadParticleRenderState state, Camera camera, float partialTicks) {
		if (this.alpha < 0.02F) {
			return;
		}
		this.extractRotatedQuad(state, camera, new Quaternionf().rotateY(this.yaw), partialTicks);
	}

	@Override
	protected SingleQuadParticle.Layer getLayer() {
		return SingleQuadParticle.Layer.TRANSLUCENT;
	}
}
