package dev.puddles.client.particle;

import dev.puddles.client.Sprites;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import net.minecraft.core.Direction;
import org.joml.Quaternionf;

/**
 * A darker, soaked trail covering the height of one block face, where water is running down a wall or
 * trunk. It fades in, lingers and fades out; droplets slide down over it.
 */
public class RunoffParticle extends SingleQuadParticle {
	private final float yaw;
	private final float maxAlpha;

	public RunoffParticle(ClientLevel level, double x, double y, double z, Direction face, int variant) {
		super(level, x, y, z, Sprites.runoff(variant));
		this.yaw = (float) Math.atan2(face.getStepX(), face.getStepZ());
		this.quadSize = 0.5F;
		this.hasPhysics = false;
		this.gravity = 0.0F;
		this.xd = this.yd = this.zd = 0.0;
		this.lifetime = 120 + this.random.nextInt(140);
		this.maxAlpha = 0.45F + this.random.nextFloat() * 0.25F;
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
		float fadeIn = Math.min(1.0F, this.age / 20.0F);
		float fadeOut = Math.min(1.0F, (this.lifetime - this.age) / 40.0F);
		this.alpha = this.maxAlpha * fadeIn * fadeOut;
	}

	@Override
	public void extract(QuadParticleRenderState state, Camera camera, float partialTicks) {
		if (this.alpha < 0.01F) {
			return;
		}
		this.setColor(1.0F, 1.0F, 1.0F); // the texture itself is a dark, soaked streak
		this.extractRotatedQuad(state, camera, new Quaternionf().rotateY(this.yaw), partialTicks);
	}

	@Override
	protected SingleQuadParticle.Layer getLayer() {
		return SingleQuadParticle.Layer.TRANSLUCENT;
	}
}
