package io.github.dpotentt.potentclient.modules;

import com.mojang.blaze3d.platform.NativeImage;
import java.io.IOException;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.client.Minecraft;
//? if <=26.3
//- import net.minecraft.client.renderer.texture.SimpleTexture;
//? end
import net.minecraft.client.renderer.texture.TextureContents;
//? if >=26.4
import net.minecraft.client.renderer.texture.TextureProvider2d;
//? end
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.ARGB;

/** Pictures of the game, or of the player's resource pack, without their own colours. */
public final class Repainted {
	private static final Set<Identifier> GREY = new HashSet<>();

	private Repainted() {
	}

	/** Puts a picture into the game that is made from another one, also after the resource packs change. */
	static void register(Identifier id, Identifier from, int tint) {
		//? if >=26.4
		Minecraft.getInstance().getTextureManager().registerProvider(id, new TextureProvider2d() {
			@Override
			public TextureContents prepareState(ResourceManager resources, Identifier asked) throws IOException {
				return paint(TextureContents.load(resources, from), tint);
			}
		});
		//? else
		//- Minecraft.getInstance().getTextureManager().registerAndLoad(id, new SimpleTexture(from) {
		//- 	@Override
		//- 	public TextureContents loadContents(ResourceManager resources) throws IOException {
		//- 		return paint(super.loadContents(resources), tint);
		//- 	}
		//- });
		//? end
	}

	/** The game loads its own again when it needs it the next time. */
	static void release(Identifier id) {
		Minecraft.getInstance().getTextureManager().release(id);
	}

	/** Only light and dark stay, and the lightest part gets the colour as it is. */
	private static TextureContents paint(TextureContents contents, int tint) {
		paint(contents.image(), tint);
		return contents;
	}

	/** @param tint white for a grey picture */
	public static void paint(NativeImage image, int tint) {
		int lightest = 1;
		for (int y = 0; y < image.getHeight(); y++) {
			for (int x = 0; x < image.getWidth(); x++) {
				int color = image.getPixel(x, y);
				lightest = ARGB.alpha(color) == 0 ? lightest : Math.max(lightest, light(color));
			}
		}
		for (int y = 0; y < image.getHeight(); y++) {
			for (int x = 0; x < image.getWidth(); x++) {
				int color = image.getPixel(x, y);
				int light = light(color) * 255 / lightest;
				image.setPixel(x, y, ARGB.multiply(ARGB.color(ARGB.alpha(color), light, light, light), tint));
			}
		}
	}

	/** Mostly the strongest part, so that red hearts aren't darker than yellow ones, and a little of the others for the shine. */
	private static int light(int color) {
		int most = Math.max(ARGB.red(color), Math.max(ARGB.green(color), ARGB.blue(color)));
		return (most * 3 + (ARGB.red(color) + ARGB.green(color) + ARGB.blue(color)) / 3) / 4;
	}

	/** @param sprite of the game's own surface, such as {@code hud/heart/full} */
	static Identifier grey(Identifier sprite) {
		Identifier id = sprite.withPath(path -> "potent_grey/" + path);
		if (GREY.add(id)) {
			register(id, sprite.withPath(path -> "textures/gui/sprites/" + path + ".png"), -1);
		}
		return id;
	}
}
