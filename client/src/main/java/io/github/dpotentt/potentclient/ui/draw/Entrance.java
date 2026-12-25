package io.github.dpotentt.potentclient.ui.draw;

/** Lets the parts of a screen come in one after the other when it opens. Everything works from the first moment. */
public final class Entrance {
	private static final float DELAY = 0.018f;
	private static final float LENGTH = 0.22f;

	private long start;

	/** Starts again with the next frame. */
	public void restart() {
		this.start = 0;
	}

	/** @return from 0 to 1, how far the part with this number has come in */
	public float of(Canvas canvas, int number) {
		if (Motion.isStill()) {
			return 1;
		}
		if (this.start == 0) {
			this.start = canvas.frameTime();
		}
		float passed = (canvas.frameTime() - this.start) / 1e9f - number * DELAY;
		float rest = 1 - Math.clamp(passed / LENGTH, 0, 1);
		return 1 - rest * rest * rest;
	}
}
