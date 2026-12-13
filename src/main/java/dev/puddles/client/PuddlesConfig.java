package dev.puddles.client;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Simple properties-file config stored at config/puddles.properties.
 * Delete the file to reset it to defaults.
 */
public final class PuddlesConfig {
	private static final Logger LOGGER = LoggerFactory.getLogger("puddles");

	/** Random small/medium puddles on open ground. */
	public static boolean randomPuddles = true;
	/** A connected band of water along the foot of walls, steps and tree trunks. */
	public static boolean edgePuddles = true;
	/** Water drips falling from leaves and from the edges of roofs, ledges and overhangs. */
	public static boolean drips = true;
	/** Little droplets running down the sides of blocks and tree trunks. */
	public static boolean streaks = true;
	/** Real (screen-space) reflections in water; off falls back to simple sky-tinted puddles. */
	public static boolean reflections = true;
	/** About one open snow/sand patch in four builds up as a small 3D mound. */
	public static boolean mounds = true;
	/** At night, lights reflect in puddles as bright streaks. */
	public static boolean nightLights = true;
	/** Water splashed out of puddles leaves wet marks on the ground that dry up. */
	public static boolean splashMarks = true;

	/** How big random puddles get (1 = normal). */
	public static double puddleSize = 1.0;
	/** Share of open snow/sand patches that become 3D mounds (0..1). */
	public static double moundChance = 0.25;
	/** How tall snow/sand mounds grow (1 = normal). */
	public static double moundHeight = 1.0;
	/** How strongly water mirrors its surroundings (1 = normal). */
	public static double reflectionStrength = 1.0;
	/** The gentle ripples always moving across water (1 = normal). */
	public static double surfaceRipples = 1.0;
	/** Raindrops rippling puddles (1 = normal, 0 = off). */
	public static double rainRipples = 1.0;
	/** Waves from footsteps, landings and drips (1 = normal, 0 = off). */
	public static double footstepWaves = 1.0;
	/** How deep the bowl under deep puddles looks (1 = normal, 0 = flat). */
	public static double puddleDepth = 1.0;
	/** Brightness of the night light streaks (1 = normal). */
	public static double nightLightStrength = 1.0;
	/** How much ground splashed water soaks (1 = normal). */
	public static double splashMarkStrength = 1.0;
	/** The glint that runs across some puddles at low angles (1 = normal, 0 = off). */
	public static double shimmer = 1.0;

	/** Horizontal radius (in blocks) around the player that gets puddles. */
	public static int radius = 24;
	/** Chance per ground block of a random puddle (0.008 = roughly one puddle every 11x11 blocks). */
	public static double puddleDensity = 0.025;
	/** Multiplier for how many drips and streaks are spawned. */
	public static double dripRate = 1.0;
	/** Seconds of rain until surfaces are fully soaked. */
	public static int soakSeconds = 240;
	/** Seconds after rain stops until everything has dried out. */
	public static int dryingSeconds = 60;

	private PuddlesConfig() {}

	public static void load() {
		Path file = FabricLoader.getInstance().getConfigDir().resolve("puddles.properties");
		Properties p = new Properties();
		if (Files.exists(file)) {
			try (Reader r = Files.newBufferedReader(file)) {
				p.load(r);
			} catch (IOException e) {
				LOGGER.warn("Could not read {}, using defaults", file, e);
			}
		}

		randomPuddles = bool(p, "randomPuddles", randomPuddles);
		edgePuddles = bool(p, "edgePuddles", edgePuddles);
		drips = bool(p, "drips", drips);
		streaks = bool(p, "streaks", streaks);
		reflections = bool(p, "reflections", reflections);
		puddleSize = Math.clamp(num(p, "puddleSize", puddleSize), 0.4, 2.0);
		moundChance = Math.clamp(num(p, "moundChance", moundChance), 0.0, 1.0);
		moundHeight = Math.clamp(num(p, "moundHeight", moundHeight), 0.25, 3.0);
		reflectionStrength = Math.clamp(num(p, "reflectionStrength", reflectionStrength), 0.0, 1.6);
		surfaceRipples = Math.clamp(num(p, "surfaceRipples", surfaceRipples), 0.0, 3.0);
		rainRipples = Math.clamp(num(p, "rainRipples", rainRipples), 0.0, 3.0);
		footstepWaves = Math.clamp(num(p, "footstepWaves", footstepWaves), 0.0, 2.0);
		puddleDepth = Math.clamp(num(p, "puddleDepth", puddleDepth), 0.0, 2.0);
		nightLightStrength = Math.clamp(num(p, "nightLightStrength", nightLightStrength), 0.0, 3.0);
		splashMarkStrength = Math.clamp(num(p, "splashMarkStrength", splashMarkStrength), 0.0, 2.0);
		shimmer = Math.clamp(num(p, "shimmer", shimmer), 0.0, 3.0);
		mounds = bool(p, "mounds", mounds);
		nightLights = bool(p, "nightLights", nightLights);
		splashMarks = bool(p, "splashMarks", splashMarks);
		radius = (int) Math.max(8, Math.min(64, num(p, "radius", radius)));
		puddleDensity = Math.max(0, Math.min(0.2, num(p, "puddleDensity", puddleDensity)));
		// Files written by older versions still hold the old defaults: move them to the new ones.
		boolean oldDefaults = !p.containsKey("configVersion");
		dripRate = Math.max(0, Math.min(5, num(p, "dripRate", dripRate)));
		soakSeconds = (int) Math.max(1, num(p, "soakSeconds", soakSeconds));
		dryingSeconds = (int) Math.max(1, num(p, "dryingSeconds", dryingSeconds));
		if ((int) num(p, "configVersion", 1) < 3 && dryingSeconds == 300) {
			dryingSeconds = 60; // puddles now dry up about a minute after the rain stops
		}
		if (oldDefaults) {
			if (puddleDensity == 0.008) {
				puddleDensity = 0.025;
			}
			if (soakSeconds == 40) {
				soakSeconds = 240;
			}
			if (dryingSeconds == 150) {
				dryingSeconds = 60;
			}
		}

		save(file);
	}

	/** Write the current settings (from the settings screen). */
	public static void save() {
		save(FabricLoader.getInstance().getConfigDir().resolve("puddles.properties"));
	}

	private static void save(Path file) {
		Properties p = new Properties();
		p.setProperty("randomPuddles", Boolean.toString(randomPuddles));
		p.setProperty("edgePuddles", Boolean.toString(edgePuddles));
		p.setProperty("drips", Boolean.toString(drips));
		p.setProperty("streaks", Boolean.toString(streaks));
		p.setProperty("reflections", Boolean.toString(reflections));
		p.setProperty("puddleSize", Double.toString(puddleSize));
		p.setProperty("moundChance", Double.toString(moundChance));
		p.setProperty("moundHeight", Double.toString(moundHeight));
		p.setProperty("reflectionStrength", Double.toString(reflectionStrength));
		p.setProperty("surfaceRipples", Double.toString(surfaceRipples));
		p.setProperty("rainRipples", Double.toString(rainRipples));
		p.setProperty("footstepWaves", Double.toString(footstepWaves));
		p.setProperty("puddleDepth", Double.toString(puddleDepth));
		p.setProperty("nightLightStrength", Double.toString(nightLightStrength));
		p.setProperty("splashMarkStrength", Double.toString(splashMarkStrength));
		p.setProperty("shimmer", Double.toString(shimmer));
		p.setProperty("mounds", Boolean.toString(mounds));
		p.setProperty("nightLights", Boolean.toString(nightLights));
		p.setProperty("splashMarks", Boolean.toString(splashMarks));
		p.setProperty("radius", Integer.toString(radius));
		p.setProperty("puddleDensity", Double.toString(puddleDensity));
		p.setProperty("configVersion", "3");
		p.setProperty("dripRate", Double.toString(dripRate));
		p.setProperty("soakSeconds", Integer.toString(soakSeconds));
		p.setProperty("dryingSeconds", Integer.toString(dryingSeconds));
		try {
			Files.createDirectories(file.getParent());
			try (Writer w = Files.newBufferedWriter(file)) {
				p.store(w, "Puddles & Stuff (client-side). Also editable in game: /puddle settings, or Mod Menu.");
			}
		} catch (IOException e) {
			LOGGER.warn("Could not write {}", file, e);
		}
	}

	private static boolean bool(Properties p, String key, boolean def) {
		String v = p.getProperty(key);
		return v == null ? def : Boolean.parseBoolean(v.trim());
	}

	private static double num(Properties p, String key, double def) {
		String v = p.getProperty(key);
		if (v == null) {
			return def;
		}
		try {
			return Double.parseDouble(v.trim());
		} catch (NumberFormatException e) {
			return def;
		}
	}
}
