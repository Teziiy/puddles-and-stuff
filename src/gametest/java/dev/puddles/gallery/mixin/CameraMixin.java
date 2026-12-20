package dev.puddles.gallery.mixin;

import dev.puddles.gallery.CineCam;
import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Camera.class)
public abstract class CameraMixin {
	@Shadow
	private boolean detached;

	@Shadow
	protected abstract void setRotation(float yRot, float xRot);

	@Shadow
	protected abstract void setPosition(double x, double y, double z);

	@Inject(method = "alignWithEntity", at = @At("TAIL"))
	private void gallery$freeCamera(float partialTicks, CallbackInfo ci) {
		if (CineCam.active) {
			this.setRotation(CineCam.yaw, CineCam.pitch);
			this.setPosition(CineCam.x, CineCam.y, CineCam.z);
			this.detached = true; // draw the player's own body
		}
	}
}
