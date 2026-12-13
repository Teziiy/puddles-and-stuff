package dev.puddles.client.mixin;

import dev.puddles.client.IrisCompat;
import dev.puddles.client.WaterRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Draw reflective water once the world's solid and translucent geometry is in the frame.
 *
 * Without shaders that's right before the outline pass. With an Iris shader pack the world is drawn
 * into the pack's own buffers and only lands in the main framebuffer when Iris runs its final pass
 * at the very end of the level render, so the water is drawn after that, on top of the finished,
 * shaded image (reflecting exactly what the pack rendered).
 */
@Mixin(LevelRenderer.class)
public class LevelRendererMixin {
	@Inject(method = "executeOutline", at = @At("HEAD"))
	private void puddles$drawWater(CallbackInfo ci) {
		WaterRenderer.captureCamera();
		if (!IrisCompat.shaderPackInUse()) {
			WaterRenderer.render();
		}
	}

	@Inject(method = "render", at = @At(value = "INVOKE", target = "Lorg/joml/Matrix4fStack;popMatrix()Lorg/joml/Matrix4fStack;", shift = At.Shift.AFTER))
	private void puddles$drawWaterAfterShaders(CallbackInfo ci) {
		if (IrisCompat.shaderPackInUse()) {
			WaterRenderer.render();
		}
	}
}
