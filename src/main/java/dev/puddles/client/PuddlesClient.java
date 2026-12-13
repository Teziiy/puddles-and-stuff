package dev.puddles.client;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;

/**
 * Puddles & Stuff: entirely client side. Nothing is registered and nothing is sent to the
 * server, so it works on any server (vanilla included) and other players don't need it.
 */
public class PuddlesClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		PuddlesConfig.load();
		ClientTickEvents.END_CLIENT_TICK.register(PuddlesClient::tick);
		// "/puddle settings" opens the settings screen. A client-side command, so it works on any server.
		net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback.EVENT.register((dispatcher, context) -> dispatcher.register(
			net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal("puddle").then(
				net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal("settings").executes(c -> {
					openSettings = true; // after the chat screen has closed
					return 1;
				})
			)
		));
	}

	private static boolean openSettings;

	private static void tick(Minecraft mc) {
		if (openSettings) {
			openSettings = false;
			mc.setScreenAndShow(new PuddlesSettingsScreen(null));
		}
		ClientLevel level = mc.level;
		if (level == null || mc.player == null) {
			Wetness.reset();
			OwnParticles.clear();
			return;
		}
		if (mc.isPaused()) {
			return;
		}
		OwnParticles.tick(mc);
		Wetness.tick(mc, level);
		PuddleManager.tick(mc, level);
		WaterRenderer.tick();
		WetSurfaceEffects.tick(mc, level);
	}
}
