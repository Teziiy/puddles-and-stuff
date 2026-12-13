package dev.puddles.client.mixin;

import dev.puddles.client.OwnParticles;
import net.minecraft.client.Camera;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.state.level.ParticlesRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import net.minecraft.client.particle.Particle;
import net.minecraft.core.particles.ParticleOptions;

/** Draws the mod's own particle groups right after vanilla's. Client-side only. */
@Mixin(ParticleEngine.class)
public abstract class ParticleEngineMixin {
	@Inject(method = "extract", at = @At("TAIL"))
	private void puddles$extractOwn(ParticlesRenderState state, Frustum frustum, Camera camera, float partialTicks, CallbackInfo ci) {
		OwnParticles.extract(state, frustum, camera, partialTicks);
	}

	/**
	 * Vanilla particles landing on a puddle (sprint footprints, rain splashes) show up smeared in the
	 * water's reflection and fight its own ripples: don't spawn them there.
	 */
	@Inject(method = "createParticle", at = @At("HEAD"), cancellable = true)
	private void puddles$skipOverWater(ParticleOptions options, double x, double y, double z, double xd, double yd, double zd, CallbackInfoReturnable<Particle> cir) {
		if (dev.puddles.client.PuddleManager.inWater(x, y, z)) {
			cir.setReturnValue(null);
		}
	}
}
