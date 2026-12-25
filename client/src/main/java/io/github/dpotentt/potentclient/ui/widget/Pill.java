package io.github.dpotentt.potentclient.ui.widget;

import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Motion;
import io.github.dpotentt.potentclient.ui.draw.Paint;
import io.github.dpotentt.potentclient.ui.draw.Palette;

/** The small switch at the end of a line. */
public final class Pill {
	public static final float WIDTH = 21;
	private static final float THICK = 11;

	private final Motion position;

	public Pill(boolean on) {
		this.position = new Motion(on ? 1 : 0, 0.05f);
	}

	/** @param strength below 1 if it can't be used */
	public void draw(Canvas canvas, float left, float middle, boolean on, float lit, float strength) {
		float state = this.position.to(canvas, on);
		float top = middle - THICK / 2;
		canvas.box(left, top, WIDTH, THICK, THICK / 2, Palette.fade(Palette.mix(0xFF2A2634, 0xFF37324A, lit), strength));
		canvas.box(left, top, WIDTH, THICK, THICK / 2, Paint.BRAND.fade(state * strength));
		float knob = left + THICK / 2 + (WIDTH - THICK) * state;
		canvas.hexagon(knob, middle, 9.5f, Paint.of(Palette.fade(Palette.mix(0xFFB9B4C7, Palette.WHITE, state), strength)), Paint.of(0));
	}
}
