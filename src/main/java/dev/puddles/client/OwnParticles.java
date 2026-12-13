package dev.puddles.client;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.QuadParticleGroup;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.state.level.ParticlesRenderState;

/**
 * The mod's particles live in their own groups instead of vanilla's shared pool.
 *
 * Vanilla starts randomly refusing new particles once ~12k are alive (heavy rain gets close), so
 * puddles placed there could silently go missing, leaving gaps in the edge bands. Here puddles
 * have a pool of their own that nothing else competes for, and short-lived effects (droplets,
 * trails, ripples) have a second one, so they can never crowd the puddles out either.
 * {@link dev.puddles.client.mixin.ParticleEngineMixin} draws both alongside vanilla's particles.
 */
public final class OwnParticles {
	private static QuadParticleGroup puddles;
	private static QuadParticleGroup effects;
	private static ClientLevel level;

	private OwnParticles() {}

	private static void ensure(Minecraft mc) {
		if (puddles == null || mc.level != level) {
			level = mc.level;
			puddles = new QuadParticleGroup(mc.particleEngine, ParticleRenderType.SINGLE_QUADS);
			effects = new QuadParticleGroup(mc.particleEngine, ParticleRenderType.SINGLE_QUADS);
		}
	}

	/** Returns false if it could not be added (only if 16k puddles already exist). */
	public static boolean addPuddle(SingleQuadParticle p) {
		ensure(Minecraft.getInstance());
		return puddles.add(p);
	}

	public static void addEffect(SingleQuadParticle p) {
		ensure(Minecraft.getInstance());
		effects.add(p);
	}

	public static void tick(Minecraft mc) {
		ensure(mc);
		puddles.tickParticles();
		effects.tickParticles();
	}

	public static void clear() {
		puddles = null;
		effects = null;
		level = null;
	}

	/** Called while vanilla gathers particles for the frame. Puddles first so effects draw over them. */
	public static void extract(ParticlesRenderState state, Frustum frustum, Camera camera, float partialTicks) {
		WaterRenderer.beginFrame();
		if (puddles != null && !puddles.isEmpty()) {
			state.add(puddles.extractRenderState(frustum, camera, partialTicks));
		}
		if (effects != null && !effects.isEmpty()) {
			state.add(effects.extractRenderState(frustum, camera, partialTicks));
		}
	}
}
