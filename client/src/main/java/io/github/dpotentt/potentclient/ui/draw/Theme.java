package io.github.dpotentt.potentclient.ui.draw;

import net.minecraft.util.ARGB;

/**
 * Other colours for Potent Client's own menus. Everything is drawn in the colours of {@link Palette}, and on the way to the screen
 * these become the player's: what is purple, what is nearly black, and what is white or grey.
 */
public final class Theme {
	/** Of the purple that most things have, so lighter and darker ones stay lighter and darker. */
	private static final float PURPLE = brightness(Palette.PURPLE);

	private static int accent;
	private static int background;
	private static int text;
	/** Only the menus change, and not what is drawn over the game or what shows a colour to choose. */
	private static boolean menu;

	private Theme() {
	}

	/** @param accent and the others: 0 leaves them as they are */
	public static void set(int accent, int background, int text) {
		Theme.accent = accent;
		Theme.background = background;
		Theme.text = text;
	}

	/** Called around everything that a menu draws (see ScreenMixin). @return what it was, for afterwards */
	public static boolean menu(boolean on) {
		boolean before = menu;
		menu = on;
		return before;
	}

	private static float brightness(int color) {
		return (0.3f * ARGB.red(color) + 0.59f * ARGB.green(color) + 0.11f * ARGB.blue(color)) / 255;
	}

	/** @return the colour that is shown instead */
	static int of(int color) {
		if (!menu || (accent | background | text) == 0) {
			return color;
		}
		int red = ARGB.red(color);
		int green = ARGB.green(color);
		int blue = ARGB.blue(color);
		int most = Math.max(red, Math.max(green, blue));
		int least = Math.min(red, Math.min(green, blue));
		if (most < 0x38) {
			// Cards are a little brighter than what is behind them, and that stays.
			return background == 0 ? color : keep(color, brighter(background, (most - 0x0C) / 255f));
		}
		// Dark things such as the track of a slider have only a little purple in them, and grey letters as well.
		if (most - least > (least < 0x50 ? 20 : 60)) {
			boolean purple = blue == most && green == least && red - green > (blue - red) / 2;
			return !purple || accent == 0 ? color : keep(color, shade(accent, brightness(color) / PURPLE));
		}
		return text == 0 || least < 0x50 ? color : keep(color, ARGB.multiply(text | 0xFF000000, ARGB.color(255, most, most, most)));
	}

	private static int keep(int color, int with) {
		return color & 0xFF000000 | with & 0xFFFFFF;
	}

	private static int brighter(int color, float by) {
		return by >= 0 ? Palette.mix(color, Palette.WHITE, by) : Palette.mix(color, Palette.BLACK, -by);
	}

	private static int shade(int color, float factor) {
		return factor > 1 ? Palette.mix(color, Palette.WHITE, Math.min(1, (factor - 1) * 0.6f)) : Palette.mix(Palette.BLACK, color, factor);
	}
}
