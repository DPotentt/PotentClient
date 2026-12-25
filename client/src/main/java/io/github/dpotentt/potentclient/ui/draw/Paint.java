package io.github.dpotentt.potentclient.ui.draw;

/** One colour, or two that flow into each other across a shape. */
public record Paint(int from, int to, float across, float down) {
	/** The purple of the main buttons, which is the same in the launcher. */
	public static final Paint BRAND = of(Palette.FILL);

	public static Paint of(int color) {
		return new Paint(color, color, 0, 0);
	}

	public static Paint leftToRight(int from, int to) {
		return new Paint(from, to, 1, 0);
	}

	public static Paint topToBottom(int from, int to) {
		return new Paint(from, to, 0, 1);
	}

	public Paint fade(float alpha) {
		return alpha >= 1 ? this : new Paint(Palette.fade(this.from, alpha), Palette.fade(this.to, alpha), this.across, this.down);
	}

	/** @param x and y from 0 to 1 inside the shape */
	int at(float x, float y) {
		return this.from == this.to ? this.from : Palette.mix(this.from, this.to, x * this.across + y * this.down);
	}

	boolean isInvisible() {
		return this.from >>> 24 == 0 && this.to >>> 24 == 0;
	}
}
