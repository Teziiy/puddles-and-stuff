package dev.puddles.gallery;

import dev.puddles.client.PuddleManager;
import dev.puddles.client.PuddlesConfig;
import dev.puddles.client.Wetness;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Close-up "macro" footage for the store page, meant to be run with a shader pack and the free camera
 * ({@link CineCam}): feet splashing through a puddle, puddles forming in a time-lapse, water running down
 * bark, streaks and the wet strip along a wall, drops falling off its edge, raindrops ringing the surface,
 * lanterns at night, and dry/wet pairs for before-and-after comparisons.
 */
final class ShowcaseCapture {
	private final ClientGameTestContext ctx;
	private final TestServerContext server;
	private final Path out;

	ShowcaseCapture(ClientGameTestContext ctx, TestServerContext server, Path out) {
		this.ctx = ctx;
		this.server = server;
		this.out = out;
	}

	void run() {
		int[] v = server.computeOnServer(GalleryCapture::findVillage);
		int vx = v[0], vy = v[1], vz = v[2];
		log("Village at " + vx + " " + vy + " " + vz);
		cmd("effect give @a minecraft:invisibility infinite 0 true");
		cmd("gamerule spawn_mobs false");
		hover(vx, vy, vz);
		ctx.waitTicks(200); // shader compile + chunks
		cmd("weather rain");
		cmd("time set 1000");
		ctx.waitTicks(700);

		if ("snowsand".equals(System.getenv("PUDDLES_SHOWCASE_ONLY"))) {
			PuddlesConfig.moundChance = 1.0; // slider maximum: every open patch becomes a mound
			PuddlesConfig.puddleSize = 2.0; // Size slider maximum
			surfaceShots("snow", net.minecraft.world.level.biome.Biomes.SNOWY_PLAINS, Wetness.Surface.SNOW, 6000);
			surfaceShots("sand", net.minecraft.world.level.biome.Biomes.SAVANNA, Wetness.Surface.SAND, 11600);
			CineCam.active = false;
			fov(80);
			return;
		}
		double[] q = biggestPuddle(vx, vy, vz);
		if (q == null) {
			log("No puddle found");
			return;
		}
		log("Puddle " + q[0] + " " + q[1] + " " + q[2] + " size " + q[3]);
		double[] dir = openDirection(q);
		double ux = dir[0], uz = dir[1];      // from the puddle towards open ground
		double px = -uz, pz = ux;             // across
		clearPlants(q[0], q[1], q[2], 8);
		cmd("kill @e[type=!minecraft:player]");

		// PUDDLES_SHOWCASE_ONLY=jump re-shoots just the jump.
		boolean onlyJump = "jump".equals(System.getenv("PUDDLES_SHOWCASE_ONLY"));
		boolean onlyWalls = "walls".equals(System.getenv("PUDDLES_SHOWCASE_ONLY"));
		int cx = 0, g = 0, cz = 0;
		if (!onlyJump) {
		int[] c = server.computeOnServer(s -> flatSpot(s.overworld(), vx, vz, (int) q[0], (int) q[2]));
		log("Set piece at " + c[0] + " " + c[1] + " " + c[2]);
		cx = c[0];
		g = c[1];
		cz = c[2];
		buildSetPiece(cx, g, cz);

		// ---------- In the rain: macro shots of the set piece (drip amount at the slider's 300% maximum)
		PuddlesConfig.dripRate = 3.0;
		hover(cx, g, cz);
		cmd("time set 2500");
		ctx.waitTicks(500); // soak the new blocks, trunk scan
		int[] trunk = {cx + 4, g, cz - 4, g + 6};
		log("Trunk at " + trunk[0] + " " + trunk[1] + " " + trunk[2] + " top " + trunk[3]);

		if (!onlyWalls) {
		// Bark: water running down the trunk, a tight lens.
		fov(30);
		double bx = trunk[0] + 0.5, bz = trunk[2] + 0.5;
		cam(bx - 1.6, trunk[1] + 2.6, bz + 1.3, bx, trunk[1] + 3.9, bz);
		ctx.waitTicks(40);
		frames("bark", 90, 1);
		fov(45);
		cam(bx - 3.6, trunk[1] + 1.2, bz + 3.4, bx, trunk[1] + 3.0, bz);
		ctx.waitTicks(20);
		frames("bark_wide", 70, 1);

		}

		// Wall face: streaks and trickles running down, wet strip at the base.
		fov(45);
		cam(cx + 0.5, g + 1.2, cz + 7.8, cx - 2.5, g + 1.4, cz + 3.5);
		ctx.waitTicks(30);
		frames("wall", 90, 1);
		// Along the foot of the wall: the soaked strip of water hugging the blocks.
		fov(45);
		cam(cx + 2.4, g + 0.32, cz + 4.4, cx - 5, g + 0.05, cz + 3.6);
		ctx.waitTicks(20);
		frames("edge", 60, 1);
		if (onlyWalls) {
			fov(45);
			cam(cx + 0.5, g + 1.2, cz + 7.8, cx - 2.5, g + 1.4, cz + 3.5);
			shot("wall_wet");
			CineCam.active = false;
			return;
		}
		// Looking up at the top edge: drops running over the lip and falling.
		fov(50);
		cam(cx - 0.6, g + 0.35, cz + 6.6, cx - 2.6, g + 2.6, cz + 4.4);
		ctx.waitTicks(20);
		frames("edge_drip", 120, 1);
		PuddlesConfig.dripRate = 1.0;

		// ---------- The big puddle in the rain, lens right on the surface
		hover(q[0], q[1], q[2]);
		cmd("kill @e[type=!minecraft:player]");
		cmd("time set 12900");
		ctx.waitTicks(80);
		fov(32);
		cam(q[0] - ux * 1.5, q[1] + 0.42, q[2] - uz * 1.5, q[0] + ux * 0.6, q[1] + 0.02, q[2] + uz * 0.6);
		ctx.waitTicks(20);
		frames("rain_macro", 60, 1);
		cmd("time set 18000");
		ctx.waitTicks(40);
		frames("rain_night", 60, 1);

		}

		// ---------- Golden hour, clear: feet through the water
		weather("clear");
		cmd("time set 12150");
		cmd("effect clear @a");
		cmd("effect give @a minecraft:resistance infinite 4 true");
		cmd("gamemode survival @a");
		ctx.waitTicks(40);
		fov(40);
		if (!onlyJump) {
			walkPass("feet_walk", q, ux, uz, px, pz, false);
			walkPass("feet_run", q, -ux, -uz, px, pz, true);
		}
		// Jump in the middle, seen from the water's edge.
		cmd(String.format(Locale.ROOT, "tp @a %.2f %.3f %.2f %.1f 0", q[0], q[1] + 0.05, q[2], yawOf(ux, uz)));
		fov(50);
		cam(q[0] + px * 3.4 - ux * 0.8, q[1] + 0.5, q[2] + pz * 3.4 - uz * 0.8, q[0], q[1] + 0.8, q[2]);
		ctx.waitTicks(100);
		frames("jump_close_before", 6, 2);
		ctx.runOnClient(mc -> mc.player.jumpFromGround());
		frames("jump_close", 22, 1);
		ctx.runOnClient(mc -> mc.player.jumpFromGround());
		frames("jump_close2", 50, 1);
		if (onlyJump) {
			CineCam.active = false;
			return;
		}

		// Night with the lanterns, clear: streaks of light in a still mirror.
		cmd("gamemode spectator @a");
		cmd("effect give @a minecraft:invisibility infinite 0 true");
		hover(q[0], q[1], q[2]);
		placeLanterns(q, ux, uz);
		cmd("time set 18000");
		ctx.waitTicks(60);
		fov(45);
		cam(q[0] - ux * 2.6, q[1] + 0.5, q[2] - uz * 2.6, q[0] + ux * 2.0, q[1] + 0.55, q[2] + uz * 2.0);
		ctx.waitTicks(40);
		shot("night_lanterns");

		// ---------- Before and after, then the time-lapse of puddles forming
		int[] ov = overview(vx, vz);
		double[] formCam = {q[0] - ux * 4.5 + px * 1.5, q[1] + 2.6, q[2] - uz * 4.5 + pz * 1.5};
		cmd("time set 6000");
		ctx.waitTicks(40);
		fov(60);
		fov(55);
		cam(formCam[0], formCam[1], formCam[2], q[0], q[1], q[2]);
		ctx.waitTicks(20);
		shot("form_wet");
		fov(45);
		cam(cx + 0.5, g + 1.2, cz + 7.8, cx - 2.5, g + 1.4, cz + 3.5);
		ctx.waitTicks(20);
		shot("wall_wet");

		// Dry everything out.
		PuddlesConfig.dryingSeconds = 3;
		hover(q[0], q[1], q[2]);
		ctx.waitFor(mc -> Wetness.get() <= 0.0F, 2000);
		ctx.waitTicks(160);
		fov(45);
		cam(cx + 0.5, g + 1.2, cz + 7.8, cx - 2.5, g + 1.4, cz + 3.5);
		ctx.waitTicks(20);
		shot("wall_dry");
		fov(55);
		cam(formCam[0], formCam[1], formCam[2], q[0], q[1], q[2]);
		ctx.waitTicks(20);
		shot("form_dry");

		// Time-lapse: the rain comes and the puddles grow.
		PuddlesConfig.dryingSeconds = 600;
		PuddlesConfig.soakSeconds = 35;
		cmd("weather rain");
		Path tl = dir("forming");
		for (int i = 0; i < 160; i++) {
			ctx.takeScreenshot(TestScreenshotOptions.of(String.format(Locale.ROOT, "%04d", i)).withDestinationDir(tl).disableCounterPrefix());
			ctx.waitTicks(9);
		}
		PuddlesConfig.soakSeconds = 10;
		CineCam.active = false;
		fov(80);
	}

	/** Walks (or sprints) straight through the puddle while the lens slides along beside the feet. */
	private void walkPass(String name, double[] q, double ux, double uz, double px, double pz, boolean sprint) {
		walkPass(name, q, ux, uz, px, pz, sprint, 0.0);
	}

	private void walkPass(String name, double[] q, double ux, double uz, double px, double pz, boolean sprint, double lift) {
		double sx = q[0] - ux * 4.5, sz = q[2] - uz * 4.5;
		cmd(String.format(Locale.ROOT, "tp @a %.2f %.3f %.2f %.1f 10", sx, q[1] + 0.05, sz, yawOf(ux, uz)));
		double side = sprint ? 2.2 : 1.7;
		cam(sx + px * side - ux * 0.6, q[1] + 0.34 + lift, sz + pz * side - uz * 0.6, sx + ux * 0.4, q[1] + 0.3 + lift, sz + uz * 0.4);
		ctx.waitTicks(80); // calm water
		Path d = dir(name);
		ctx.getInput().holdKey(o -> o.keyUp);
		if (sprint) {
			ctx.getInput().holdKey(o -> o.keySprint);
		}
		int total = sprint ? 46 : 60;
		for (int i = 0; i < total; i++) {
			if (i == total - 8) {
				ctx.getInput().releaseKey(o -> o.keyUp);
				ctx.getInput().releaseKey(o -> o.keySprint);
			}
			double[] at = ctx.computeOnClient(mc -> new double[] {mc.player.getX(), mc.player.getZ()});
			// The camera lags a little behind and to the side, low over the water.
			cam(at[0] + px * side - ux * 0.6, q[1] + 0.34 + lift, at[1] + pz * side - uz * 0.6, at[0] + ux * 0.4, q[1] + 0.3 + lift, at[1] + uz * 0.4);
			ctx.takeScreenshot(TestScreenshotOptions.of(String.format(Locale.ROOT, "%04d", i)).withDestinationDir(d).disableCounterPrefix());
			ctx.waitTicks(1);
		}
	}

	/** Snow or sand: a close-up of a mound, feet wading through it, the trench left behind, and mounds building up. */
	private void surfaceShots(String name, net.minecraft.resources.ResourceKey<net.minecraft.world.level.biome.Biome> biome, Wetness.Surface surface, int time) {
		int[] spot = server.computeOnServer(sv -> {
			ServerLevel level = sv.overworld();
			var found = level.findClosestBiome3d(h -> h.is(biome), new BlockPos(0, 64, 0), 6400, 32, 64);
			BlockPos b = found == null ? BlockPos.ZERO : found.getFirst();
			return new int[] {b.getX(), height(level, b.getX(), b.getZ()), b.getZ()};
		});
		log(name + " spot " + spot[0] + " " + spot[1] + " " + spot[2]);
		// Level a clearing so the patches have flat open ground to settle on.
		String groundBlock = "minecraft:grass_block";
		cmd("fill %d %d %d %d %d %d minecraft:air", spot[0] - 11, spot[1], spot[2] - 11, spot[0] + 11, spot[1] + 14, spot[2] + 11);
		cmd("fill %d %d %d %d %d %d " + groundBlock, spot[0] - 11, spot[1] - 3, spot[2] - 11, spot[0] + 11, spot[1] - 1, spot[2] + 11);
		PuddlesConfig.soakSeconds = 10;
		PuddlesConfig.dryingSeconds = 600;
		cmd("gamemode spectator @a");
		cmd("effect give @a minecraft:invisibility infinite 0 true");
		weather("clear");
		hover(spot[0], spot[1], spot[2]);
		ctx.waitTicks(200);
		clearPlants(spot[0], spot[1], spot[2], 14);
		cmd("fill %d %d %d %d %d %d minecraft:air replace minecraft:dead_bush", spot[0] - 14, spot[1] - 1, spot[2] - 14, spot[0] + 14, spot[1] + 2, spot[2] + 14);
		cmd("time set " + time);
		cmd("weather rain");
		ctx.waitTicks(700);
		double[] q = bestPatch(spot[0], spot[2], surface, spot[1]);
		if (q == null) {
			log("No " + name + " patch");
			return;
		}
		log(name + " patch " + q[0] + " " + q[1] + " " + q[2] + " size " + q[3]);
		double[] dir = openDirection(q);
		double ux = dir[0], uz = dir[1], px = -uz, pz = ux;

		// The close-ups under a clear sky: the mounds stay put once the weather stops.
		weather("clear");
		ctx.waitTicks(40);

		// Low over the mound.
		fov(34);
		cam(q[0] - ux * 1.7 + px * 0.3, q[1] + 0.5, q[2] - uz * 1.7 + pz * 0.3, q[0] + ux * 0.6, q[1] + 0.12, q[2] + uz * 0.6);
		ctx.waitTicks(20);
		frames(name + "_macro", 60, 1);

		// Wading through it.
		cmd("effect clear @a");
		cmd("effect give @a minecraft:resistance infinite 4 true");
		cmd("gamemode survival @a");
		ctx.waitTicks(20);
		fov(40);
		walkPass(name + "_walk", q, ux, uz, px, pz, false, 0.12);
		walkPass(name + "_run", q, -ux, -uz, px, pz, true, 0.12);

		// The trench left behind, seen from the end of the path.
		cmd("gamemode spectator @a");
		cmd("effect give @a minecraft:invisibility infinite 0 true");
		hover(q[0], q[1], q[2]);
		fov(50);
		cam(q[0] - ux * 3.0 + px * 0.5, q[1] + 1.2, q[2] - uz * 3.0 + pz * 0.5, q[0] + ux * 1.5, q[1], q[2] + uz * 1.5);
		ctx.waitTicks(10);
		shot(name + "_tracks");

		// Clear it all away, then watch the mounds build up again.
		double[] fc = {q[0] - ux * 4.5 + px * 1.5, q[1] + 2.6, q[2] - uz * 4.5 + pz * 1.5};
		PuddlesConfig.dryingSeconds = 3;
		cmd("weather clear");
		ctx.waitFor(mc -> Wetness.get() <= 0.0F, 2400);
		ctx.waitTicks(160);
		PuddlesConfig.dryingSeconds = 600;
		PuddlesConfig.soakSeconds = 35;
		fov(55);
		cam(fc[0], fc[1], fc[2], q[0], q[1], q[2]);
		ctx.waitTicks(20);
		shot(name + "_dry");
		cmd("weather rain");
		Path tl = dir(name + "_forming");
		for (int i = 0; i < 160; i++) {
			ctx.takeScreenshot(TestScreenshotOptions.of(String.format(Locale.ROOT, "%04d", i)).withDestinationDir(tl).disableCounterPrefix());
			ctx.waitTicks(9);
		}
		shot(name + "_wet");
		PuddlesConfig.soakSeconds = 10;
	}

	private double[] bestPatch(double x, double z, Wetness.Surface surface, int y) {
		List<double[]> all = new ArrayList<>(ctx.computeOnClient(mc -> PuddleManager.biggestPuddles(x, z, 9, surface, 20)));
		all.removeIf(p -> Math.abs(p[1] - y) > 0.5);
		double[] best = null;
		for (double[] p : all) {
			int around = 0;
			for (int i = 0; i < 8; i++) {
				double a = i * Math.PI / 4;
				if (Math.abs(ground(p[0] + Math.cos(a) * 4.5, p[2] + Math.sin(a) * 4.5) - p[1]) <= 1.0) {
					around++;
				}
			}
			if (around >= 6 && (best == null || p[3] > best[3])) {
				best = p;
			}
		}
		return best != null ? best : (all.isEmpty() ? null : all.get(0));
	}

	/** Level ground near (x, z): a 13x13 square all at one height with no water on it. */
	private static int[] flatAny(ServerLevel level, int x0, int z0, boolean sand) {
		for (int r = 0; r <= 240; r += 3) {
			for (int dx = -r; dx <= r; dx += 3) {
				for (int dz = -r; dz <= r; dz += 3) {
					if (Math.max(Math.abs(dx), Math.abs(dz)) != r) {
						continue;
					}
					int x = x0 + dx, z = z0 + dz;
					int h = height(level, x, z);
					boolean ok = true;
					for (int ax = -6; ax <= 6 && ok; ax++) {
						for (int az = -6; az <= 6 && ok; az++) {
							BlockPos top = new BlockPos(x + ax, height(level, x + ax, z + az) - 1, z + az);
							ok = height(level, x + ax, z + az) == h && level.getFluidState(top).isEmpty()
								&& (sand ? level.getBlockState(top).is(Blocks.SAND)
									: level.getBlockState(top).is(Blocks.GRASS_BLOCK) || level.getBlockState(top).is(Blocks.SNOW_BLOCK));
						}
					}
					if (ok) {
						return new int[] {x, h, z};
					}
				}
			}
		}
		return new int[] {x0, height(level, x0, z0), z0};
	}

	private void buildSetPiece(int cx, int g, int cz) {
		cmd("fill %d %d %d %d %d %d minecraft:air replace minecraft:short_grass", cx - 8, g, cz - 8, cx + 8, g + 2, cz + 8);
		cmd("fill %d %d %d %d %d %d minecraft:air replace minecraft:tall_grass", cx - 8, g, cz - 8, cx + 8, g + 2, cz + 8);
		cmd("fill %d %d %d %d %d %d minecraft:air replace #minecraft:small_flowers", cx - 8, g, cz - 8, cx + 8, g + 2, cz + 8);
		// A garden wall out in the open, rained on from both sides.
		cmd("fill %d %d %d %d %d %d minecraft:mossy_cobblestone", cx - 5, g, cz + 3, cx + 1, g, cz + 3);
		cmd("fill %d %d %d %d %d %d minecraft:stone_bricks", cx - 5, g + 1, cz + 3, cx + 1, g + 2, cz + 3);
		// Open to the sky, so rain streaks the face and pools along the foot on both sides.
		cmd("setblock %d %d %d minecraft:lantern", cx - 5, g + 3, cz + 3);
		// A tree.
		int tx = cx + 4, tz = cz - 4;
		cmd("fill %d %d %d %d %d %d minecraft:oak_leaves[persistent=true]", tx - 2, g + 5, tz - 2, tx + 2, g + 6, tz + 2);
		cmd("fill %d %d %d %d %d %d minecraft:oak_leaves[persistent=true]", tx - 1, g + 7, tz - 1, tx + 1, g + 7, tz + 1);
		cmd("fill %d %d %d %d %d %d minecraft:oak_log", tx, g, tz, tx, g + 6, tz);
	}

	private void placeLanterns(double[] q, double ux, double uz) {
		double reach = 2.2 + q[3] * 0.8;
		for (double side : new double[] {-0.9, 0.0, 0.9}) {
			int lx = (int) Math.floor(q[0] + ux * reach + uz * side * reach);
			int lz = (int) Math.floor(q[2] + uz * reach - ux * side * reach);
			int ly = ground(lx + 0.5, lz + 0.5);
			cmd("setblock %d %d %d minecraft:oak_fence", lx, ly, lz);
			cmd("setblock %d %d %d minecraft:lantern", lx, ly + 1, lz);
		}
	}

	private void clearPlants(double x, double y, double z, int r) {
		for (String b : new String[] {"minecraft:short_grass", "minecraft:tall_grass", "#minecraft:small_flowers"}) {
			cmd("fill %d %d %d %d %d %d minecraft:air replace " + b, (int) x - r, (int) y - 1, (int) z - r, (int) x + r, (int) y + 2, (int) z + r);
		}
	}

	private double[] biggestPuddle(int vx, int vy, int vz) {
		List<double[]> all = new ArrayList<>();
		for (int[] off : new int[][] {{0, 0}, {16, 0}, {-16, 0}, {0, 16}, {0, -16}}) {
			int ox = vx + off[0], oz = vz + off[1];
			hover(ox, vy, oz);
			ctx.waitTicks(60);
			all.addAll(ctx.computeOnClient(mc -> PuddleManager.biggestPuddles(ox, oz, 20, Wetness.Surface.WATER, 6)));
		}
		double[] best = null;
		for (double[] p : all) {
			// Wants open, level ground all round so both the walk and the low lens fit.
			int around = 0;
			for (int i = 0; i < 8; i++) {
				double a = i * Math.PI / 4;
				if (ground(p[0] + Math.cos(a) * 4.5, p[2] + Math.sin(a) * 4.5) <= p[1] + 0.6) {
					around++;
				}
			}
			if (around >= 6 && (best == null || p[3] > best[3])) {
				best = p;
			}
		}
		return best;
	}

	/** Unit vector (x, z) from the puddle towards the most open, level side. */
	private double[] openDirection(double[] q) {
		double bestA = 0;
		int bestScore = -1;
		for (int i = 0; i < 8; i++) {
			double a = i * Math.PI / 4;
			int score = 0;
			for (double r = 1.5; r <= 6; r += 0.5) {
				if (ground(q[0] + Math.cos(a) * r, q[2] + Math.sin(a) * r) <= q[1] + 0.6) {
					score++;
				}
			}
			if (score > bestScore) {
				bestScore = score;
				bestA = a;
			}
		}
		// The walk goes through the puddle along this line, and the camera sits beside it.
		return new double[] {Math.cos(bestA), Math.sin(bestA)};
	}

	private static int[] flatSpot(ServerLevel level, int vx, int vz, int avoidX, int avoidZ) {
		int[] best = null;
		double bestD = Double.MAX_VALUE;
		for (int dx = -60; dx <= 60; dx += 3) {
			for (int dz = -60; dz <= 60; dz += 3) {
				int x = vx + dx, z = vz + dz;
				double d = dx * dx + dz * dz;
				if (d < 100 || d >= bestD || (x - avoidX) * (x - avoidX) + (z - avoidZ) * (z - avoidZ) < 225) {
					continue;
				}
				int h = height(level, x, z);
				boolean ok = true;
				for (int ax = -6; ax <= 6 && ok; ax++) {
					for (int az = -6; az <= 6 && ok; az++) {
						BlockPos top = new BlockPos(x + ax, height(level, x + ax, z + az) - 1, z + az);
						ok = height(level, x + ax, z + az) == h && (level.getBlockState(top).is(Blocks.GRASS_BLOCK) || level.getBlockState(top).is(Blocks.DIRT_PATH)) && level.getFluidState(top.above()).isEmpty();
					}
				}
				if (ok) {
					best = new int[] {x, h, z};
					bestD = d;
				}
			}
		}
		if (best == null) {
			best = new int[] {vx + 20, height(level, vx + 20, vz + 20), vz + 20};
		}
		return best;
	}

	private static int[] findTrunk(ServerLevel level, int x, int z) {
		for (int r = 0; r <= 3; r++) {
			for (int dx = -r; dx <= r; dx++) {
				for (int dz = -r; dz <= r; dz++) {
					int top = height(level, x + dx, z + dz) - 1;
					BlockPos p = new BlockPos(x + dx, top, z + dz);
					if (level.getBlockState(p).is(BlockTags.LOGS)) {
						int bottom = top;
						while (level.getBlockState(p.atY(bottom - 1)).is(BlockTags.LOGS)) {
							bottom--;
						}
						return new int[] {x + dx, bottom, z + dz, top};
					}
				}
			}
		}
		return new int[] {x, height(level, x, z), z, height(level, x, z) + 4};
	}

	private static int height(ServerLevel level, int x, int z) {
		return level.getChunk(x >> 4, z >> 4).getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15) + 1;
	}

	private int[] overview(int x, int z) {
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

	/** Keep the (invisible) player floating above a spot, so puddles there are simulated. */
	private void hover(double x, double y, double z) {
		cmd(String.format(Locale.ROOT, "tp @a %.2f %.2f %.2f", x, y + 7, z));
	}

	private void cam(double x, double y, double z, double tx, double ty, double tz) {
		CineCam.set(x, y, z, tx, ty, tz);
	}

	private void fov(int f) {
		ctx.runOnClient(mc -> mc.options.fov().set(f));
	}

	private void weather(String w) {
		cmd("weather " + w);
		if (w.equals("clear")) {
			ctx.waitFor(mc -> mc.level != null && mc.level.getRainLevel(1f) < 0.05f, 1200);
		} else {
			ctx.waitFor(mc -> mc.level != null && mc.level.getRainLevel(1f) > 0.9f, 1200);
		}
	}

	private static float yawOf(double ux, double uz) {
		return (float) Math.toDegrees(Math.atan2(-ux, uz));
	}

	private Path dir(String name) {
		Path d = out.resolve(name);
		try {
			Files.createDirectories(d);
		} catch (Exception e) {
			throw new RuntimeException(e);
		}
		return d;
	}

	private void frames(String name, int count, int step) {
		Path d = dir(name);
		for (int i = 0; i < count; i++) {
			ctx.takeScreenshot(TestScreenshotOptions.of(String.format(Locale.ROOT, "%04d", i)).withDestinationDir(d).disableCounterPrefix());
			ctx.waitTicks(step);
		}
	}

	private void shot(String name) {
		ctx.takeScreenshot(TestScreenshotOptions.of(name).withDestinationDir(out).disableCounterPrefix());
	}

	private int ground(double x, double z) {
		return server.computeOnServer(s -> s.overworld().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (int) Math.floor(x), (int) Math.floor(z)));
	}

	private void cmd(String format, Object... args) {
		server.runCommand(args.length == 0 ? format : String.format(Locale.ROOT, format, args));
	}

	private static void log(String s) {
		System.out.println("[gallery] " + s);
	}
}
