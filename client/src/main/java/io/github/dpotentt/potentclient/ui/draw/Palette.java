package io.github.dpotentt.potentclient.ui.draw;

import net.minecraft.util.ARGB;

/** Black, white and purple: the launcher's colours (launcher/src/app.css). */
public final class Palette {
	public static final int BLACK = 0xFF000000;
	public static final int NIGHT = 0xFF08070C;
	public static final int CARD = 0xFF0F0D16;
	public static final int SURFACE = 0xFF18151F;
	public static final int SURFACE_LIT = 0xFF221E2C;
	/** Thin lines around cards, over any background. */
	public static final int LINE = 0x17FFFFFF;
	public static final int LINE_LIT = 0x2EFFFFFF;
	public static final int WHITE = 0xFFFFFFFF;
	public static final int TEXT = 0xFFF6F4FB;
	public static final int MUTED = 0xFFA7A2B5;
	public static final int FAINT = 0xFF6F6A7D;
	public static final int PURPLE = 0xFFA855F7;
	public static final int PURPLE_LIGHT = 0xFFC084FC;
	/** For large areas with white words on them. */
	public static final int FILL = 0xFF8B3DEA;
	public static final int WARNING = 0xFFF5B841;
	public static final int DANGER = 0xFFF87171;

	private Palette() {
	}

	/** @param alpha from 0 to 1, on top of the colour's own */
	public static int fade(int color, float alpha) {
		return alpha >= 1 ? color : ARGB.multiplyAlpha(color, Math.max(0, alpha));
	}

	/** Each part of one colour as strong as that part of the other: white leaves it as it is. */
	public static int times(int color, int tint) {
		return ARGB.multiply(color, tint);
	}

	/** @param amount how much of the second colour, from 0 to 1 */
	public static int mix(int from, int to, float amount) {
		if (amount <= 0) {
			return from;
		}
		return amount >= 1 ? to : ARGB.srgbLerp(amount, from, to);
	}
}
