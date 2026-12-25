package io.github.dpotentt.potentclient.ui.draw;

/**
 * The kinds of text. Letters are drawn for exactly the size they have on the screen. They grow a little slower
 * than the GUI scale, so they stay readable at scale 1 and leave more room at scale 4.
 */
public enum Type {
	SMALL(false, 5, 5),
	BODY(false, 5, 6),
	STRONG(true, 5, 6),
	TITLE(true, 5, 10),
	ENTRY(true, 5, 13),
	MARK(true, 6, 19);

	/** The height of a capital letter in Manrope, compared to the size of the font. */
	private static final float CAPITAL = 0.72f;

	final boolean bold;
	private final int base;
	private final int step;

	Type(boolean bold, int base, int step) {
		this.bold = bold;
		this.base = base;
		this.step = step;
	}

	/** The size of the font in real pixels. */
	int pixels(float scale) {
		return Math.round(this.base + this.step * scale);
	}

	static float capital(int pixels) {
		return pixels * CAPITAL;
	}
}
