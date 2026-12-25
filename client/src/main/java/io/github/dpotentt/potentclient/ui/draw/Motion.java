package io.github.dpotentt.potentclient.ui.draw;

/** A number that follows its target smoothly, and equally fast at every frame rate. */
public final class Motion {
	/** For players who don't want moving menus: everything is at its target at once. */
	private static boolean still;

	private final float seconds;
	private float value;
	private long lastFrame;

	/** @param seconds after which about two thirds of the way are done */
	public Motion(float start, float seconds) {
		this.value = start;
		this.seconds = seconds;
	}

	public static void still(boolean on) {
		still = on;
	}

	public static boolean isStill() {
		return still;
	}

	/** Call this once in every frame. */
	public float to(Canvas canvas, float target) {
		long now = canvas.frameTime();
		if (this.lastFrame != 0) {
			float passed = (now - this.lastFrame) / 1e9f;
			this.value += (target - this.value) * (1 - (float) Math.exp(-passed / this.seconds));
		}
		this.lastFrame = now;
		if (still || Math.abs(target - this.value) < 0.002f) {
			this.value = target;
		}
		return this.value;
	}

	public float to(Canvas canvas, boolean on) {
		return this.to(canvas, on ? 1 : 0);
	}

	public float value() {
		return this.value;
	}

	/** Goes there without a movement. */
	public void set(float value) {
		this.value = value;
	}
}
