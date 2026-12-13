package dev.puddles.client;

import java.util.function.Consumer;
import java.util.function.DoubleFunction;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;
import net.minecraft.network.chat.Component;

/**
 * Puddles & Stuff settings: opened with /puddle settings, or from Mod Menu. Built on the game's own scrolling
 * options list, so it looks like the vanilla settings screens and scrolls when it doesn't fit.
 */
public final class PuddlesSettingsScreen extends OptionsSubScreen {
	private static final int BUTTON_W = 150;

	public PuddlesSettingsScreen(Screen parent) {
		super(parent, Minecraft.getInstance().options, Component.literal("Puddles & Stuff Settings"));
	}

	@Override
	protected void addOptions() {
		list.addHeader(Component.literal("Puddles"));
		list.addSmall(
			toggle("Random puddles", PuddlesConfig.randomPuddles, v -> PuddlesConfig.randomPuddles = v,
				"Puddles that collect in dips on open ground while it rains."),
			toggle("Puddles along walls", PuddlesConfig.edgePuddles, v -> PuddlesConfig.edgePuddles = v,
				"Water that pools along the foot of walls, steps and tree trunks."));
		list.addSmall(
			new Slider("Amount", 0.0, 0.08, PuddlesConfig.puddleDensity, v -> Math.round(v / 0.025 * 100) + "%",
				v -> PuddlesConfig.puddleDensity = v, "How many random puddles form."),
			new Slider("Size", 0.4, 2.0, PuddlesConfig.puddleSize, v -> Math.round(v * 100) + "%",
				v -> PuddlesConfig.puddleSize = v, "How big random puddles can grow (they still stop at walls and steps)."));
		list.addSmall(
			new Slider("Depth", 0.0, 2.0, PuddlesConfig.puddleDepth, v -> Math.round(v * 100) + "%",
				v -> PuddlesConfig.puddleDepth = v, "How deep the bowl under big puddles looks. 0% makes them flat."),
			new Slider("Range", 8, 64, PuddlesConfig.radius, v -> Math.round(v) + " blocks",
				v -> PuddlesConfig.radius = (int) Math.round(v), "How far around you puddles appear. Lower is faster."));

		list.addHeader(Component.literal("Weather"));
		list.addSmall(
			new Slider("Soak time", 10, 600, PuddlesConfig.soakSeconds, v -> Math.round(v) + " s",
				v -> PuddlesConfig.soakSeconds = (int) Math.round(v), "How long it rains before everything is fully soaked."),
			new Slider("Drying time", 10, 600, PuddlesConfig.dryingSeconds, v -> Math.round(v) + " s",
				v -> PuddlesConfig.dryingSeconds = (int) Math.round(v), "How long everything takes to dry after the rain stops."));

		list.addHeader(Component.literal("Water"));
		list.addSmall(
			toggle("Reflections", PuddlesConfig.reflections, v -> PuddlesConfig.reflections = v,
				"Real reflections of the world in the water. Off uses simple sky-tinted puddles."),
			new Slider("Reflection strength", 0.0, 1.6, PuddlesConfig.reflectionStrength, v -> Math.round(v * 100) + "%",
				v -> PuddlesConfig.reflectionStrength = v, "How strongly the water mirrors its surroundings."));
		list.addSmall(
			new Slider("Surface ripples", 0.0, 3.0, PuddlesConfig.surfaceRipples, v -> Math.round(v * 100) + "%",
				v -> PuddlesConfig.surfaceRipples = v, "The gentle ripples always moving across the water."),
			new Slider("Rain ripples", 0.0, 3.0, PuddlesConfig.rainRipples, v -> Math.round(v * 100) + "%",
				v -> PuddlesConfig.rainRipples = v, "Rings from raindrops landing in puddles. 0% turns them off."));
		list.addSmall(
			new Slider("Footstep waves", 0.0, 2.0, PuddlesConfig.footstepWaves, v -> Math.round(v * 100) + "%",
				v -> PuddlesConfig.footstepWaves = v, "Waves and sloshing when you walk, jump or drip into water. 0% turns them off."),
			new Slider("Shimmer", 0.0, 3.0, PuddlesConfig.shimmer, v -> Math.round(v * 100) + "%",
				v -> PuddlesConfig.shimmer = v, "The glint that runs across some puddles at low angles."));
		list.addSmall(
			toggle("Night light streaks", PuddlesConfig.nightLights, v -> PuddlesConfig.nightLights = v,
				"At night, torches and lamps reflect as bright streaks, like a wet street."),
			new Slider("Streak brightness", 0.0, 3.0, PuddlesConfig.nightLightStrength, v -> Math.round(v * 100) + "%",
				v -> PuddlesConfig.nightLightStrength = v, "How bright the night light streaks are."));
		list.addSmall(
			toggle("Splash wet marks", PuddlesConfig.splashMarks, v -> PuddlesConfig.splashMarks = v,
				"Water you splash out of a puddle darkens the ground by the shore until it dries."),
			new Slider("Wet mark strength", 0.0, 2.0, PuddlesConfig.splashMarkStrength, v -> Math.round(v * 100) + "%",
				v -> PuddlesConfig.splashMarkStrength = v, "How much ground splashed water soaks."));

		list.addHeader(Component.literal("Snow & Sand"));
		list.addSmall(
			toggle("3D mounds", PuddlesConfig.mounds, v -> PuddlesConfig.mounds = v,
				"Some snow and sand patches build up as small 3D mounds you can wade through."),
			new Slider("Mound chance", 0.0, 1.0, PuddlesConfig.moundChance, v -> Math.round(v * 100) + "%",
				v -> PuddlesConfig.moundChance = v, "How many open snow/sand patches become mounds."));
		list.addSmall(java.util.List.<AbstractWidget>of(
			new Slider("Mound height", 0.25, 3.0, PuddlesConfig.moundHeight, v -> Math.round(v * 100) + "%",
				v -> PuddlesConfig.moundHeight = v, "How tall snow and sand mounds grow.")));

		list.addHeader(Component.literal("Drips & Running Water"));
		list.addSmall(
			toggle("Drips", PuddlesConfig.drips, v -> PuddlesConfig.drips = v,
				"Water dripping off leaves, roof edges and overhangs."),
			toggle("Water running down walls", PuddlesConfig.streaks, v -> PuddlesConfig.streaks = v,
				"Wet trails and droplets running down walls and tree trunks."));
		list.addSmall(java.util.List.<AbstractWidget>of(
			new Slider("Drip amount", 0.0, 3.0, PuddlesConfig.dripRate, v -> Math.round(v * 100) + "%",
				v -> PuddlesConfig.dripRate = v, "How many drips and droplets appear.")));
	}

	private static AbstractWidget toggle(String label, boolean value, Consumer<Boolean> set, String tip) {
		return CycleButton.onOffBuilder(value)
			.withTooltip(v -> Tooltip.create(Component.literal(tip)))
			.create(0, 0, BUTTON_W, 20, Component.literal(label), (button, v) -> set.accept(v));
	}

	@Override
	public void removed() {
		// Nothing of the game's own options changes here; just save ours and rebuild the puddles so
		// changes to amount, size, range and mounds show straight away.
		PuddlesConfig.save();
		PuddleManager.clear();
	}

	private static final class Slider extends AbstractSliderButton {
		private final String label;
		private final double min;
		private final double max;
		private final DoubleFunction<String> format;
		private final Consumer<Double> set;

		Slider(String label, double min, double max, double value, DoubleFunction<String> format, Consumer<Double> set, String tip) {
			super(0, 0, BUTTON_W, 20, Component.empty(), Math.clamp((value - min) / (max - min), 0.0, 1.0));
			this.label = label;
			this.min = min;
			this.max = max;
			this.format = format;
			this.set = set;
			setTooltip(Tooltip.create(Component.literal(tip)));
			updateMessage();
		}

		private double current() {
			return min + (max - min) * value;
		}

		@Override
		protected void updateMessage() {
			setMessage(Component.literal(label + ": " + format.apply(current())));
		}

		@Override
		protected void applyValue() {
			set.accept(current());
		}
	}
}
