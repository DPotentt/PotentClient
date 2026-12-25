package io.github.dpotentt.potentclient.ui.draw;

import io.github.dpotentt.potentclient.PotentClient;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GlyphSource;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.util.FormattedCharSequence;
import org.jspecify.annotations.Nullable;

/**
 * The letters of the interface: Manrope, which has the Latin, Greek and Cyrillic alphabets. Text with other
 * letters is shown in the game's own font, which has them all, at about the same height.
 */
final class Fonts {
	/** The height of a capital letter in the game's own font. */
	private static final int GAME_CAPITAL = 7;
	/** Chinese, Japanese and Korean characters have two dots in every unit, which need a real pixel each. */
	private static final int SMALLEST_ZOOM = 2;

	/** @param zoom how many real pixels one unit of the font has */
	record Choice(Font font, int zoom, float capital) {
	}

	private final Map<String, byte[]> files = new HashMap<>();
	private final Map<Integer, Face> faces = new HashMap<>();
	private final Map<Type, Face> typing = new HashMap<>();

	Choice choose(Type type, float scale, FormattedCharSequence text) {
		int pixels = type.pixels(scale);
		Face face = this.faces.computeIfAbsent(type.bold ? -pixels : pixels, size -> this.open(type.bold, pixels, 1, 0, null));
		float capital = Type.capital(pixels);
		if (text.accept((position, style, codepoint) -> face.knows(codepoint))) {
			return new Choice(face.font(), 1, capital);
		}
		int zoom = Math.max(SMALLEST_ZOOM, Math.round(capital / GAME_CAPITAL));
		return new Choice(Minecraft.getInstance().font, zoom, GAME_CAPITAL * zoom);
	}

	/** A font for the game's own text fields, measured in GUI pixels. It takes missing letters from the game. */
	Font typing(Type type, int scale) {
		// The line that letters stand on is 3 GUI pixels below the middle of a field, for the game's own letters.
		int lower = Math.round(Type.capital(type.pixels(scale)) / 2 - 3 * scale);
		return this.typing.computeIfAbsent(type, wanted -> this.open(type.bold, type.pixels(scale), scale, lower,
				Minecraft.getInstance().font.provider.glyphs(FontDescription.DEFAULT))).font();
	}

	private Face open(boolean bold, int pixels, int unit, int lower, @Nullable GlyphSource otherwise) {
		String name = bold ? "manrope-extrabold" : "manrope-medium";
		byte[] file = this.files.computeIfAbsent(name, Fonts::read);
		return new Face(Minecraft.getInstance().getTextureManager(), name, file, pixels, unit, lower, otherwise);
	}

	private static byte[] read(String name) {
		try (InputStream file = PotentClient.resource("font/" + name + ".ttf")) {
			return file.readAllBytes();
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	/** Forgets all letters. Another GUI scale needs them in other sizes. */
	void clear() {
		this.faces.values().forEach(Face::close);
		this.faces.clear();
		this.typing.values().forEach(Face::close);
		this.typing.clear();
	}
}
