package dev.puddles.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.data.AtlasIds;
import net.minecraft.resources.Identifier;

/**
 * Looks up the mod's sprites on the vanilla particle atlas. The particle atlas stitches every
 * texture in textures/particle/ of every namespace, so no particle types need to be registered
 * (registering them would make the mod required on servers).
 */
public final class Sprites {
	public static final int PUDDLE_COUNT = 32;
	public static final int EDGE_COUNT = 10;
	public static final int CORNER_COUNT = 4;
	public static final int RIPPLE_FRAMES = 6;
	public static final int DROPLET_COUNT = 3;

	private Sprites() {}

	private static TextureAtlasSprite get(String name) {
		TextureAtlas atlas = Minecraft.getInstance().getAtlasManager().getAtlasOrThrow(AtlasIds.PARTICLES);
		return atlas.getSprite(Identifier.fromNamespaceAndPath("puddles", name));
	}

	private static String prefix(Wetness.Surface s) {
		return switch (s) {
			case WATER -> "puddle";
			case SNOW -> "snow";
			case SAND -> "sand";
		};
	}

	public static TextureAtlasSprite puddle(Wetness.Surface s, int i) {
		return get(prefix(s) + "_" + Math.floorMod(i, PUDDLE_COUNT));
	}

	public static TextureAtlasSprite edge(Wetness.Surface s, int i) {
		return get(prefix(s) + "_edge_" + Math.floorMod(i, EDGE_COUNT));
	}

	public static TextureAtlasSprite trail() {
		return get("trail");
	}

	public static TextureAtlasSprite corner(Wetness.Surface s, int i) {
		return get(prefix(s) + "_corner_" + Math.floorMod(i, CORNER_COUNT));
	}

	public static TextureAtlasSprite runoff(int i) {
		return get("runoff_" + Math.floorMod(i, DROPLET_COUNT));
	}

	public static TextureAtlasSprite droplet(int i) {
		return get("droplet_" + Math.floorMod(i, DROPLET_COUNT));
	}
}
