package dev.puddles.client;

import java.lang.reflect.Method;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Iris support, without needing Iris to be installed.
 *
 * With a shader pack on, Iris draws the world into its own buffers and refuses to draw render
 * pipelines it has no shader-pack program for (like the puddle reflection shader), so the water
 * would simply vanish. While a pack is in use the water is drawn after Iris's final pass instead,
 * on top of the finished image, where Iris no longer intercepts anything.
 */
public final class IrisCompat {
	private static final Logger LOGGER = LoggerFactory.getLogger("puddles");
	private static Object api;
	private static Method inUse;
	private static boolean broken;

	static {
		if (FabricLoader.getInstance().isModLoaded("iris")) {
			try {
				Class<?> c = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
				api = c.getMethod("getInstance").invoke(null);
				inUse = c.getMethod("isShaderPackInUse");
				LOGGER.info("Iris found: puddle water is drawn after the shader pack's final pass while a pack is on");
			} catch (Throwable t) {
				broken = true;
				LOGGER.warn("Iris found but its API couldn't be read; assuming a shader pack is on", t);
			}
		}
	}

	private IrisCompat() {}

	/** True while an Iris shader pack is active (or Iris is present but couldn't be asked). */
	public static boolean shaderPackInUse() {
		if (broken) {
			return true;
		}
		if (inUse == null) {
			return false;
		}
		try {
			return (boolean) inUse.invoke(api);
		} catch (Throwable t) {
			broken = true;
			return true;
		}
	}
}
