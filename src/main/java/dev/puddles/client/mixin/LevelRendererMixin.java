package dev.puddles.client.mixin;

import dev.puddles.client.WaterRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Draw reflective water once the world's solid and translucent geometry is in the frame. */
@Mixin(LevelRenderer.class)
public class LevelRendererMixin {
	@Inject(method = "executeOutline", at = @At("HEAD"))
	private void puddles$drawWater(CallbackInfo ci) {
		WaterRenderer.render();
	}
}
