package io.github.dpotentt.potentclient.ui.draw;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;

/**
 * Texts in Minecraft's own letters, for everything that is shown while playing. The menus have the letters of {@link Type}.
 * A letter's pixels are always whole ones of the screen, so it stays sharp.
 */
public final class GameText {
	/** Of a capital letter. */
	private static final float HEIGHT = 7;

	private GameText() {
	}

	private static Font font() {
		return Minecraft.getInstance().font;
	}

	/** Without the gap behind the last letter. */
	public static float width(Component text) {
		return Math.max(0, font().width(text) - 1);
	}

	/** @return the largest size, up to 1, in which a text has room */
	public static float fit(Canvas canvas, Component text, float room) {
		float width = width(text);
		if (width <= room) {
			return 1;
		}
		return (float) Math.max(1, Math.floor(room / width * canvas.scale())) / canvas.scale();
	}

	/** @param middle the height at which the middle of the capital letters is */
	public static void draw(Canvas canvas, Component text, float x, float middle, int color, boolean shadow) {
		canvas.move(x, middle - HEIGHT / 2);
		canvas.graphics().text(font(), text, 0, 0, Palette.fade(color, canvas.opacity()), shadow);
		canvas.moveBack();
	}

	public static void centered(Canvas canvas, Component text, float center, float middle, int color, boolean shadow) {
		draw(canvas, text, center - width(text) / 2, middle, color, shadow);
	}

	public static void right(Canvas canvas, Component text, float right, float middle, int color, boolean shadow) {
		draw(canvas, text, right - width(text), middle, color, shadow);
	}

	/** In the middle of a room that it may be too wide for. */
	public static void fitted(Canvas canvas, Component text, float center, float middle, float room, int color, boolean shadow) {
		float before = canvas.zoom(center, middle, fit(canvas, text, room));
		centered(canvas, text, 0, 0, color, shadow);
		canvas.zoomBack(before);
	}

	/** @return whether there are only emojis and signs in it, which have another size than letters */
	public static boolean isPicture(String text) {
		return !text.isEmpty() && text.codePointCount(0, text.length()) == 1 && text.codePointAt(0) >= 0x2190
				&& !Character.isLetterOrDigit(text.codePointAt(0));
	}

	/** How many pixels of the screen one pixel of an emoji has. The game would draw it half as large as a letter's, which often isn't a whole one. */
	private static int picturePixel(Canvas canvas) {
		return Math.max(1, Math.round(canvas.scale() * 0.6f));
	}

	public static float pictureSize(Canvas canvas) {
		return 16 * picturePixel(canvas) / canvas.scale();
	}

	/** A single emoji. @param x and y of its middle */
	public static void picture(Canvas canvas, Component text, float x, float y, int color) {
		float before = canvas.zoom(x, y, 2 * picturePixel(canvas) / canvas.scale());
		// It is 8 units high, one more than a capital letter.
		centered(canvas, text, 0, -0.5f, color, false);
		canvas.zoomBack(before);
	}
}
