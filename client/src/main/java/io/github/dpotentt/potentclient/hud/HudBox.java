package io.github.dpotentt.potentclient.hud;

/** A place on the screen in GUI pixels. */
public record HudBox(float left, float top, float width, float height) {
	public float right() {
		return this.left + this.width;
	}

	public float bottom() {
		return this.top + this.height;
	}

	public HudBox at(float newLeft, float newTop) {
		return new HudBox(newLeft, newTop, this.width, this.height);
	}
}
