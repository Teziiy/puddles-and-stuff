package dev.puddles.gallery;

import dev.puddles.client.PuddleManager;
import dev.puddles.client.PuddlesConfig;
import dev.puddles.client.PuddlesSettingsScreen;
import dev.puddles.client.Wetness;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.StructureTags;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Drives the game by itself to capture the store-page gallery in a real plains village: an overview and close-ups
 * of the biggest puddles at morning, noon, sunset and night, in the rain and after it, plus GIF frames of rain
 * rippling a puddle and of walking through one.
 *
 * Run with ./gradlew runClientGameTest. Output goes to the folder in the PUDDLES_GALLERY_DIR environment variable.
 */
public final class GalleryCapture implements FabricClientGameTest {
	private static final int W = 1600, H = 900;

	private Path out;
	private ClientGameTestContext ctx;
	private TestServerContext server;

	@Override
	public void runTest(ClientGameTestContext context) {
		this.ctx = context;
		String dir = System.getenv("PUDDLES_GALLERY_DIR");
		out = Path.of(dir != null ? dir : "gallery");
		try {
			Files.createDirectories(out);
		} catch (Exception e) {
			throw new RuntimeException(e);
		}

		try (TestSingleplayerContext world = context.worldBuilder()
				.setUseConsistentSettings(false)
				.adjustSettings(s -> s.setSeed("puddles-and-stuff"))
				.create()) {
			server = world.getServer();
			server.runCommand("gamerule advance_time false");
			server.runCommand("gamerule advance_weather false");
			server.runCommand("gamerule spawn_mobs false");
			server.runCommand("gamemode spectator @a");
			context.runOnClient(mc -> {
				mc.options.fov().set(80);
				mc.options.renderDistance().set(10);
				if (!mc.gui.hud.isHidden()) {
					mc.gui.hud.toggle();
				}
				// Soak quickly and stay wet for the whole capture.
				PuddlesConfig.soakSeconds = 10;
				PuddlesConfig.dryingSeconds = 600;
				// Size slider turned up a little so the big puddles are easy to see.
				PuddlesConfig.puddleSize = 1.5;
			});

			if ("showcase".equals(System.getenv("PUDDLES_GALLERY_MODE"))) {
				new ShowcaseCapture(context, server, out).run();
				return;
			}
			if ("cinematic".equals(System.getenv("PUDDLES_GALLERY_MODE"))) {
				cinematic(context);
				return;
			}

			// ---- A real plains village, soaked by rain
			int[] v = server.computeOnServer(GalleryCapture::findVillage);
			int x = v[0], z = v[2];
			log("Village at " + x + " " + v[1] + " " + z);
			look(x, v[1] + 8, z, x + 5, v[1], z + 5);
			context.waitTicks(100);
			server.runCommand("weather rain");
			server.runCommand("time set 1000");
			context.waitTicks(500);

			// The biggest puddles around the village, each with a camera spot on open ground beside it.
			List<double[]> spots = new ArrayList<>();
			for (int[] off : new int[][] {{0, 0}, {20, 0}, {-20, 0}, {0, 20}, {0, -20}, {20, 20}, {-20, -20}, {20, -20}, {-20, 20}, {40, 0}, {-40, 0}, {0, 40}, {0, -40}}) {
				int ox = x + off[0], oz = z + off[1];
				look(ox, v[1] + 8, oz, ox + 3, v[1], oz + 3);
				context.waitTicks(60);
				List<double[]> found = context.computeOnClient(mc -> PuddleManager.biggestPuddles(ox, oz, 22, Wetness.Surface.WATER, 6));
				for (double[] p : found) {
					boolean dup = spots.stream().anyMatch(q -> Math.abs(q[0] - p[0]) < 3 && Math.abs(q[2] - p[2]) < 3);
					double[] cam = dup ? null : cameraFor(p);
					if (cam != null) {
						spots.add(new double[] {p[0], p[1], p[2], p[3], cam[0], cam[1], cam[2]});
					}
				}
			}
			spots.sort((a, b) -> Double.compare(b[3], a[3]));
			while (spots.size() > 3) {
				spots.remove(spots.size() - 1);
			}
			for (double[] q : spots) {
				log("Puddle " + q[0] + " " + q[1] + " " + q[2] + " size " + q[3]);
			}
			for (double[] q : spots) {
				// Clear tall grass between the camera and the puddle so it isn't hidden.
				cmd("fill %d %d %d %d %d %d minecraft:air replace minecraft:short_grass", (int) Math.min(q[0], q[4]) - 3, (int) q[1] - 1, (int) Math.min(q[2], q[6]) - 3, (int) Math.max(q[0], q[4]) + 3, (int) q[1] + 2, (int) Math.max(q[2], q[6]) + 3);
				cmd("fill %d %d %d %d %d %d minecraft:air replace minecraft:tall_grass", (int) Math.min(q[0], q[4]) - 3, (int) q[1] - 1, (int) Math.min(q[2], q[6]) - 3, (int) Math.max(q[0], q[4]) + 3, (int) q[1] + 2, (int) Math.max(q[2], q[6]) + 3);
			}
			int[] overview = overviewSpot(x, z);

			// ---- Every time of day, in the rain and after it
			String[][] times = {{"1000", "morning"}, {"6000", "noon"}, {"12000", "sunset"}, {"18000", "night"}};
			for (String weather : new String[] {"rain", "clear"}) {
				server.runCommand("weather " + weather);
				if (weather.equals("clear")) {
					context.waitFor(mc -> mc.level != null && mc.level.getRainLevel(1f) < 0.05f, 1200);
				}
				for (String[] t : times) {
					server.runCommand("time set " + t[0]);
					look(overview[0], overview[1], overview[2], x, v[1] - 1, z);
					context.waitTicks(40);
					shot(t[1] + "_" + weather + "_village");
					for (int i = 0; i < spots.size(); i++) {
						double[] q = spots.get(i);
						look(q[4], q[5], q[6], q[0], q[1], q[2]);
						context.waitTicks(30);
						shot(t[1] + "_" + weather + "_puddle" + i);
					}
				}
			}

			if (!spots.isEmpty()) {
				double[] q = spots.get(0);
				// ---- Rain rippling the biggest puddle (GIF frames)
				server.runCommand("weather rain");
				server.runCommand("time set 6000");
				context.waitFor(mc -> mc.level != null && mc.level.getRainLevel(1f) > 0.9f, 1200);
				look(q[4], q[5], q[6], q[0], q[1], q[2]);
				context.waitTicks(40);
				frames("rain", 0, 60, 2);

				// ---- Walking through it in third person, waves sloshing out (GIF frames)
				server.runCommand("weather clear");
				context.waitFor(mc -> mc.level != null && mc.level.getRainLevel(1f) < 0.05f, 1200);
				server.runCommand("gamemode creative @a");
				double dx = q[0] - q[4], dz = q[2] - q[6];
				double len = Math.sqrt(dx * dx + dz * dz);
				double sx = q[0] - dx / len * 6, sz = q[2] - dz / len * 6;
				float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
				int sy = ground(sx, sz);
				server.runCommand(String.format(Locale.ROOT, "tp @a %.2f %d %.2f %.1f 30", sx, sy, sz, yaw));
				context.runOnClient(mc -> mc.options.setCameraType(CameraType.THIRD_PERSON_BACK));
				context.waitTicks(40);
				context.getInput().holdKey(o -> o.keyUp);
				frames("walk", 0, 34, 2);
				context.getInput().releaseKey(o -> o.keyUp);
				frames("walk_after", 0, 50, 2);

				// ---- The main GIF: jumping into the biggest puddle once it's filled right up.
				// It has been soaking all along; give the rain a little longer so it's at its fullest.
				server.runCommand("weather rain");
				context.waitTicks(400);
				server.runCommand("weather clear");
				context.waitFor(mc -> mc.level != null && mc.level.getRainLevel(1f) < 0.05f, 1200);
				double jx = q[0] - dx / len * 2.0, jz = q[2] - dz / len * 2.0;
				server.runCommand(String.format(Locale.ROOT, "tp @a %.2f %.3f %.2f %.1f 40", jx, q[1] + 0.05, jz, yaw));
				context.waitTicks(60);
				double[] at = context.computeOnClient(mc -> new double[] {mc.player.getX(), mc.player.getY(), mc.player.getZ()});
				log("Jump from " + at[0] + " " + at[1] + " " + at[2] + " towards puddle " + q[0] + " " + q[2]);
				frames("jump_before", 0, 8, 2);
				context.getInput().holdKey(o -> o.keyUp);
				context.getInput().pressKey(o -> o.keyJump);
				frames("jump", 0, 6, 2);
				context.getInput().releaseKey(o -> o.keyUp);
				at = context.computeOnClient(mc -> new double[] {mc.player.getX(), mc.player.getY(), mc.player.getZ()});
				log("Landed near " + at[0] + " " + at[1] + " " + at[2]);
				frames("jump_land", 0, 70, 2);
				context.runOnClient(mc -> mc.options.setCameraType(CameraType.FIRST_PERSON));
				server.runCommand("gamemode spectator @a");
			}

			// ---- Settings screen over the village
			server.runCommand("time set 6000");
			look(overview[0], overview[1], overview[2], x, v[1] - 1, z);
			context.runOnClient(mc -> mc.gui.hud.toggle());
			context.setScreen(() -> new PuddlesSettingsScreen(null));
			context.getInput().setCursorPos(2, 2);
			context.waitTicks(10);
			ctx.takeScreenshot(TestScreenshotOptions.of("settings").withDestinationDir(out).disableCounterPrefix());
			context.setScreen(() -> null);
		}
	}

	/**
	 * Store-page art meant to be run with a shader pack: low, close camera angles that are mostly reflection,
	 * golden hour, lantern-lit night, moody rain, a slow orbit around a big puddle, and the jump.
	 */
	private void cinematic(ClientGameTestContext context) {
		int[] v = server.computeOnServer(GalleryCapture::findVillage);
		int x = v[0], z = v[2];
		log("Village at " + x + " " + v[1] + " " + z);
		look(x, v[1] + 8, z, x + 5, v[1], z + 5);
		context.waitTicks(200); // shader compile + chunks
		server.runCommand("weather rain");
		server.runCommand("time set 1000");
		context.waitTicks(700);

		List<double[]> spots = new ArrayList<>();
		for (int[] off : new int[][] {{0, 0}, {20, 0}, {-20, 0}, {0, 20}, {0, -20}, {20, 20}, {-20, -20}, {20, -20}, {-20, 20}}) {
			int ox = x + off[0], oz = z + off[1];
			look(ox, v[1] + 8, oz, ox + 3, v[1], oz + 3);
			context.waitTicks(60);
			List<double[]> found = context.computeOnClient(mc -> PuddleManager.biggestPuddles(ox, oz, 22, Wetness.Surface.WATER, 6));
			for (double[] p : found) {
				boolean dup = spots.stream().anyMatch(q -> Math.abs(q[0] - p[0]) < 3 && Math.abs(q[2] - p[2]) < 3);
				double[] cam = dup ? null : cameraFor(p);
				if (cam != null) {
					spots.add(new double[] {p[0], p[1], p[2], p[3], cam[0], cam[1], cam[2]});
				}
			}
		}
		spots.sort((a, b) -> Double.compare(b[3], a[3]));
		if (spots.isEmpty()) {
			log("No puddles found");
			return;
		}
		while (spots.size() > 2) {
			spots.remove(spots.size() - 1);
		}
		for (double[] q : spots) {
			cmd("fill %d %d %d %d %d %d minecraft:air replace minecraft:short_grass", (int) q[0] - 7, (int) q[1] - 1, (int) q[2] - 7, (int) q[0] + 7, (int) q[1] + 2, (int) q[2] + 7);
			cmd("fill %d %d %d %d %d %d minecraft:air replace minecraft:tall_grass", (int) q[0] - 7, (int) q[1] - 1, (int) q[2] - 7, (int) q[0] + 7, (int) q[1] + 2, (int) q[2] + 7);
			log("Puddle " + q[0] + " " + q[1] + " " + q[2] + " size " + q[3]);
		}
		for (int i = 1; i < spots.size(); i++) {
			double[] s = spots.get(i);
			// Flowers right in front of the low camera hide the water.
			cmd("fill %d %d %d %d %d %d minecraft:air replace #minecraft:small_flowers", (int) s[0] - 7, (int) s[1] - 1, (int) s[2] - 7, (int) s[0] + 7, (int) s[1] + 2, (int) s[2] + 7);
		}
		double[] q = spots.get(0);
		// Lanterns on posts on the far side of the big puddle, so they shine in the water at night.
		double dx = q[0] - q[4], dz = q[2] - q[6];
		double len = Math.sqrt(dx * dx + dz * dz);
		double ux = dx / len, uz = dz / len;
		double reach = 0.9 + q[3] * 0.75;
		for (double side : new double[] {-0.9, 0.0, 0.9}) {
			int lx = (int) Math.floor(q[0] + ux * reach - uz * side * reach);
			int lz = (int) Math.floor(q[2] + uz * reach + ux * side * reach);
			int ly = ground(lx + 0.5, lz + 0.5);
			cmd("setblock %d %d %d minecraft:oak_fence", lx, ly, lz);
			cmd("setblock %d %d %d minecraft:lantern", lx, ly + 1, lz);
		}

		String[][] looks = {{"golden", "12300", "clear"}, {"dusk_rain", "12800", "rain"}, {"night_lanterns", "18000", "clear"},
				{"night_rain", "18000", "rain"}, {"morning", "500", "clear"}, {"noon", "6000", "clear"}};
		for (String[] l : looks) {
			weather(context, l[2]);
			server.runCommand("time set " + l[1]);
			for (int i = 0; i < spots.size(); i++) {
				double[] s = spots.get(i);
				// Low and close: most of the frame is reflection.
				double cx = s[0] - (s[0] - s[4]) * 0.75, cz = s[2] - (s[2] - s[6]) * 0.75;
				look(cx, s[1] + 0.75 + s[3] * 0.12, cz, s[0] + (s[0] - s[4]) * 0.6, s[1] + 0.2, s[2] + (s[2] - s[6]) * 0.6);
				context.waitTicks(60);
				shot("cine_" + l[0] + "_low" + i);
				look(s[4], s[5], s[6], s[0], s[1], s[2]);
				context.waitTicks(30);
				shot("cine_" + l[0] + "_mid" + i);
			}
		}

		// Slow orbit around the big puddle at golden hour (GIF frames).
		weather(context, "clear");
		server.runCommand("time set 12300");
		double r = 2.6 + q[3] * 0.8;
		double start = Math.atan2(q[6] - q[2], q[4] - q[0]);
		Path orbit = out.resolve("orbit");
		try {
			Files.createDirectories(orbit);
		} catch (Exception e) {
			throw new RuntimeException(e);
		}
		for (int i = 0; i < 72; i++) {
			double a = start + Math.toRadians(-28 + i * 70.0 / 71);
			double cx = q[0] + Math.cos(a) * r, cz = q[2] + Math.sin(a) * r;
			look(cx, q[1] + 1.4, cz, q[0], q[1], q[2]);
			context.waitTicks(1);
			ctx.takeScreenshot(TestScreenshotOptions.of(String.format(Locale.ROOT, "%04d", i)).withDestinationDir(orbit).disableCounterPrefix());
		}

		// Rain rippling the puddle, low angle at dusk (GIF frames).
		weather(context, "rain");
		server.runCommand("time set 12800");
		double cx = q[0] - dx * 0.7, cz = q[2] - dz * 0.7;
		look(cx, q[1] + 0.9, cz, q[0] + ux, q[1] + 0.1, q[2] + uz);
		context.waitTicks(40);
		frames("cine_rain", 0, 60, 2);

		// Jumping in the middle of it at golden hour, third person (GIF frames).
		server.runCommand("weather clear");
		context.waitFor(mc -> mc.level != null && mc.level.getRainLevel(1f) < 0.05f, 1200);
		server.runCommand("time set 12000");
		server.runCommand("gamemode creative @a");
		float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
		server.runCommand(String.format(Locale.ROOT, "tp @a %.2f %.3f %.2f %.1f 30", q[0], q[1] + 0.05, q[2], yaw));
		context.runOnClient(mc -> mc.options.setCameraType(CameraType.THIRD_PERSON_BACK));
		context.waitTicks(100); // let the water settle
		frames("cine_jump_before", 0, 10, 2);
		context.getInput().pressKey(o -> o.keyJump);
		frames("cine_jump", 0, 18, 2);
		context.getInput().pressKey(o -> o.keyJump);
		frames("cine_jump_land", 0, 70, 2);
		context.runOnClient(mc -> mc.options.setCameraType(CameraType.FIRST_PERSON));
		server.runCommand("gamemode spectator @a");

		// Wide village shots.
		int[] overview = overviewSpot(x, z);
		for (String[] l : new String[][] {{"golden", "12300", "clear"}, {"storm", "13000", "rain"}, {"night", "18000", "clear"}}) {
			weather(context, l[2]);
			server.runCommand("time set " + l[1]);
			look(overview[0], overview[1], overview[2], x, v[1] - 1, z);
			context.waitTicks(60);
			shot("cine_village_" + l[0]);
		}
	}

	private void weather(ClientGameTestContext context, String w) {
		server.runCommand("weather " + w);
		if (w.equals("clear")) {
			context.waitFor(mc -> mc.level != null && mc.level.getRainLevel(1f) < 0.05f, 1200);
		} else {
			context.waitFor(mc -> mc.level != null && mc.level.getRainLevel(1f) > 0.9f, 1200);
		}
	}

	private void cmd(String format, Object... args) {
		server.runCommand(String.format(Locale.ROOT, format, args));
	}

	private int ground(double x, double z) {
		return server.computeOnServer(s -> s.overworld().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
				(int) Math.floor(x), (int) Math.floor(z)));
	}

	/** A low camera spot on open ground a little way from the puddle, or null if it's boxed in. */
	private double[] cameraFor(double[] p) {
		double dist = 1.8 + p[3] * 1.1;
		for (int i = 0; i < 8; i++) {
			double a = i * Math.PI / 4;
			double cx = p[0] + Math.cos(a) * dist, cz = p[2] + Math.sin(a) * dist;
			double mid = ground(p[0] + Math.cos(a) * dist * 0.5, p[2] + Math.sin(a) * dist * 0.5);
			double g = ground(cx, cz);
			if (g <= p[1] + 1.2 && mid <= p[1] + 0.6) {
				return new double[] {cx, Math.max(g, p[1]) + 1.0 + p[3] * 0.3, cz};
			}
		}
		return null;
	}

	/** A spot above the rooftops a little outside the village centre, looking in. */
	private int[] overviewSpot(int x, int z) {
		int best = Integer.MAX_VALUE;
		int[] spot = null;
		for (int[] d : new int[][] {{-18, -18}, {18, -18}, {-18, 18}, {18, 18}}) {
			int top = 0;
			for (int k = 0; k <= 4; k++) {
				top = Math.max(top, ground(x + d[0] * k / 4.0, z + d[1] * k / 4.0));
			}
			int g = ground(x + d[0], z + d[1]);
			if (top - g < best) {
				best = top - g;
				spot = new int[] {x + d[0], Math.max(top, g) + 7, z + d[1]};
			}
		}
		return spot;
	}

	/** Puts the (spectator) camera at one point looking at another. */
	private void look(double x, double y, double z, double tx, double ty, double tz) {
		double dx = tx - x, dy = ty - y, dz = tz - z;
		float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
		float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
		server.runCommand(String.format(Locale.ROOT, "tp @a %.2f %.2f %.2f %.1f %.1f", x, y - 1.62, z, yaw, pitch));
		ctx.waitTicks(2);
	}

	private void frames(String name, int from, int to, int step) {
		Path dir = out.resolve(name);
		try {
			Files.createDirectories(dir);
		} catch (Exception e) {
			throw new RuntimeException(e);
		}
		int n = 0;
		for (int t = from; t <= to; t += step) {
			ctx.takeScreenshot(TestScreenshotOptions.of(String.format(Locale.ROOT, "%04d", n++))
					.withDestinationDir(dir).disableCounterPrefix());
			ctx.waitTicks(step);
		}
	}

	private void shot(String name) {
		ctx.takeScreenshot(TestScreenshotOptions.of(name).withDestinationDir(out).disableCounterPrefix());
	}

	private static void log(String s) {
		System.out.println("[gallery] " + s);
	}

	/** Of the villages near a few starting points, the one on the flattest ground (puddles like flat ground). */
	static int[] findVillage(MinecraftServer server) {
		ServerLevel level = server.overworld();
		BlockPos best = BlockPos.ZERO;
		double bestScore = Double.MAX_VALUE;
		for (int[] o : new int[][] {{0, 0}, {900, 0}, {0, 900}, {-900, 0}, {0, -900}, {900, 900}, {-900, -900}}) {
			BlockPos found = level.findNearestMapStructure(StructureTags.ON_PLAINS_VILLAGE_MAPS, new BlockPos(o[0], 64, o[1]), 50, false);
			if (found == null) {
				continue;
			}
			double sum = 0, sum2 = 0;
			int n = 0;
			for (int dx = -24; dx <= 24; dx += 4) {
				for (int dz = -24; dz <= 24; dz += 4) {
					int bx = found.getX() + dx, bz = found.getZ() + dz;
					// Load (generating if needed) so the height is real.
					int h = level.getChunk(bx >> 4, bz >> 4).getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx & 15, bz & 15);
					sum += h;
					sum2 += (double) h * h;
					n++;
				}
			}
			double variance = sum2 / n - (sum / n) * (sum / n);
			System.out.println("[gallery] Village " + found + " height variance " + variance);
			if (variance < bestScore) {
				bestScore = variance;
				best = found;
			}
		}
		int y = level.getChunk(best.getX() >> 4, best.getZ() >> 4).getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, best.getX() & 15, best.getZ() & 15);
		return new int[] {best.getX(), y + 1, best.getZ()};
	}
}
