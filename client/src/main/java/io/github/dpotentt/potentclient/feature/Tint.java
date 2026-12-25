package io.github.dpotentt.potentclient.feature;

import java.util.Locale;
import net.minecraft.util.Util;

/**
 * A colour that the player has chosen.
 *
 * @param color   with its opacity in the highest byte
 * @param rainbow whether it goes through all colours; only the opacity, the strength and the brightness stay
 */
public record Tint(int color, boolean rainbow) {
	private static final String RAINBOW = " rainbow";
	/** How long one way through the rainbow takes in milliseconds. */
	private static final int ROUND = 6000;

	public int now() {
		if (!this.rainbow) {
			return this.color;
		}
		float[] parts = hsv(this.color);
		// A grey has no colour that could change.
		float strength = parts[1] < 0.15f ? 0.65f : parts[1];
		return this.color & 0xFF000000 | rgb(Util.getMillis() % ROUND / (float) ROUND, strength, Math.max(parts[2], 0.4f));
	}

	public Tint with(int to) {
		return new Tint(to, this.rainbow);
	}

	public Tint rainbow(boolean on) {
		return new Tint(this.color, on);
	}

	/** Six digits for the colour, and two more in front of them if it can be seen through. */
	public String digits() {
		return this.color >>> 24 == 0xFF
				? String.format(Locale.ROOT, "%06X", this.color & 0xFFFFFF)
				: String.format(Locale.ROOT, "%08X", this.color);
	}

	@Override
	public String toString() {
		return "#" + this.digits() + (this.rainbow ? RAINBOW : "");
	}

	/** @throws IllegalArgumentException if it isn't written like a colour */
	public static Tint parse(String text) {
		boolean rainbow = text.endsWith(RAINBOW);
		String digits = (rainbow ? text.substring(0, text.length() - RAINBOW.length()) : text).strip();
		digits = digits.startsWith("#") ? digits.substring(1) : digits;
		if (!digits.matches("([0-9a-fA-F]{2})?[0-9a-fA-F]{6}")) {
			throw new IllegalArgumentException(text + " isn't a colour");
		}
		int color = Integer.parseUnsignedInt(digits, 16);
		return new Tint(digits.length() == 6 ? color | 0xFF000000 : color, rainbow);
	}

	/** @return where the colour is in the rainbow, how strong it is, and how bright, each from 0 to 1 */
	public static float[] hsv(int color) {
		float red = (color >> 16 & 0xFF) / 255f;
		float green = (color >> 8 & 0xFF) / 255f;
		float blue = (color & 0xFF) / 255f;
		float most = Math.max(red, Math.max(green, blue));
		float range = most - Math.min(red, Math.min(green, blue));
		float hue = 0;
		if (range > 0) {
			if (most == red) {
				hue = (green - blue) / range;
			} else if (most == green) {
				hue = 2 + (blue - red) / range;
			} else {
				hue = 4 + (red - green) / range;
			}
			hue = (hue / 6 + 1) % 1;
		}
		return new float[] {hue, most == 0 ? 0 : range / most, most};
	}

	/** @return the colour without an opacity */
	public static int rgb(float hue, float strength, float brightness) {
		float sector = hue % 1 * 6;
		int color = 0;
		for (int part = 0; part < 3; part++) {
			// Red is strongest at 0, green two sectors later and blue four.
			float away = Math.abs((sector - part * 2 + 9) % 6 - 3);
			float value = brightness * (1 - strength * Math.clamp(away - 1, 0, 1));
			color = color << 8 | Math.round(value * 255);
		}
		return color;
	}
}
