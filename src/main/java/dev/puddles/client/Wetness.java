package dev.puddles.client;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.biome.Biome;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * Tracks how wet the world is: rises while it rains, slowly falls after the rain stops.
 * Also caches the colour that puddles reflect (the sky).
 */
public final class Wetness {
	/** 0 = bone dry, 1 = fully soaked. */
	private static float wetness;
	private static float rain;
	private static ClientLevel lastLevel;
	private static final Vector3f SKY = new Vector3f(0.5F, 0.6F, 0.8F);
	/** Direction towards whichever of sun/moon is up, and how bright its reflection is (0..1). */
	private static final Vector3f LIGHT_DIR = new Vector3f(0.0F, 1.0F, 0.0F);
	private static float lightStrength;

	private Wetness() {}

	public static void tick(Minecraft mc, ClientLevel level) {
		rain = level.canHaveWeather() ? level.getRainLevel(1.0F) : 0.0F;

		if (level != lastLevel) {
			lastLevel = level;
			// Joining a world while it's already raining: start out soaked instead of bone dry.
			wetness = rain > 0.2F ? 0.85F : 0.0F;
		}

		if (rain > 0.2F) {
			wetness = Math.min(1.0F, wetness + rain / (20.0F * PuddlesConfig.soakSeconds));
		} else {
			wetness = Math.max(0.0F, wetness - 1.0F / (20.0F * PuddlesConfig.dryingSeconds));
		}

		Camera camera = mc.gameRenderer.mainCamera();
		if (camera.isInitialized()) {
			Vector3fc sky = camera.attributeProbe().getValue(EnvironmentAttributes.SKY_COLOR, 1.0F);
			float darken = 1.0F - 0.45F * rain;
			SKY.set(sky).mul(darken);

			// Same placement as the sky renderer: the sun swings through the east-west (x/y) plane.
			float angle = camera.attributeProbe().getValue(EnvironmentAttributes.SUN_ANGLE, 1.0F) * Mth.DEG_TO_RAD;
			float sx = -Mth.sin(angle);
			float sy = Mth.cos(angle);
			// Through rain clouds the reflection is a soft glow rather than a hard glint.
			float clouds = 1.0F - 0.6F * rain;
			if (sy > -0.05F) {
				LIGHT_DIR.set(sx, sy, 0.0F).normalize();
				lightStrength = Math.min(1.0F, (sy + 0.05F) * 4.0F) * clouds;
			} else {
				LIGHT_DIR.set(-sx, -sy, 0.0F).normalize();
				lightStrength = Math.min(1.0F, (-sy) * 4.0F) * 0.45F * clouds; // moonlight
			}
		}
	}

	public static org.joml.Vector3fc lightDir() {
		return LIGHT_DIR;
	}

	public static float lightStrength() {
		return lightStrength;
	}

	/** Test-only: PUDDLES_FORCE_WET=1 keeps everything soaked (for checking the shader). */
	private static final boolean FORCE_WET = "1".equals(System.getenv("PUDDLES_FORCE_WET"));

	public static float get() {
		if (FORCE_WET) {
			return 1.0F;
		}
		return wetness;
	}

	public static float rain() {
		return rain;
	}

	public static Vector3fc skyColor() {
		return SKY;
	}

	public static void reset() {
		wetness = 0.0F;
		lastLevel = null;
	}

	/** What the weather leaves behind at a spot, decided by its biome so a whole biome looks the same. */
	public enum Surface {
		/** Rainy biomes: reflective puddles, drips, droplets running down surfaces. */
		WATER,
		/** Snowy biomes: snow patches, snow drifts against walls, snow sifting off leaves. */
		SNOW,
		/** Dry biomes (desert, badlands, savanna): sand patches, sand drifts, sand trickling off edges. */
		SAND
	}

	public static Surface surface(ClientLevel level, BlockPos pos) {
		return switch (level.getBiome(pos).value().getPrecipitationAt(pos, level.getSeaLevel())) {
			case RAIN -> Surface.WATER;
			case SNOW -> Surface.SNOW;
			case NONE -> Surface.SAND;
		};
	}

	/** True when the biome at pos gets rain (not snow, not a dry desert/savanna). */
	public static boolean rainyBiome(ClientLevel level, BlockPos pos) {
		return level.getBiome(pos).value().getPrecipitationAt(pos, level.getSeaLevel()) == Biome.Precipitation.RAIN;
	}
}
