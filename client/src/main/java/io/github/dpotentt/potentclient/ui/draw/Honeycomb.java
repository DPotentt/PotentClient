package io.github.dpotentt.potentclient.ui.draw;

import java.util.List;

/** Rows of hexagons in the background that light up around the mouse. */
public final class Honeycomb {
	/** About this many rows fit on the screen, whatever its size. */
	private static final float ROWS = 9;
	private static final float SMALLEST = 34;
	/** How far apart the hexagons are, compared to touching each other. */
	private static final float SPACING = 1.1f;
	/** The part of a hexagon's height after which the next row begins. */
	private static final float ROW = 0.75f * 22 / 24;

	private final Motion mouseX = new Motion(0, 0.09f);
	private final Motion mouseY = new Motion(0, 0.09f);
	private final Motion awake = new Motion(0, 0.35f);
	private boolean placed;

	/**
	 * @param from where the pattern begins to appear
	 * @param to   where it is fully there
	 * @param x    of the mouse, or negative if it isn't there
	 */
	public void draw(Canvas canvas, float width, float height, float from, float to, float x, float y) {
		boolean there = x >= 0 && y >= 0;
		if (there && !this.placed) {
			this.mouseX.set(x);
			this.mouseY.set(y);
			this.placed = true;
		}
		float lightX = this.mouseX.to(canvas, there ? x : this.mouseX.value());
		float lightY = this.mouseY.to(canvas, there ? y : this.mouseY.value());
		float light = this.awake.to(canvas, there);

		float scale = canvas.scale();
		float size = Math.max(SMALLEST, height / ROWS);
		int pixels = Math.round(size * scale);
		float stepX = size * Hexagon.WIDTH * SPACING;
		float stepY = size * ROW * SPACING;
		float reach = size * 3.2f;
		Atlas.Cell filled = Hexagon.filled(canvas.shapes(), pixels);
		int line = Math.max(1, (int) (scale / 3));
		Atlas.Cell drawn = Hexagon.drawn(canvas.shapes(), pixels, line);
		List<Area> strips = Hexagon.strips(pixels, line);

		Quads quads = canvas.quads();
		int row = 0;
		for (float centerY = 0; centerY < height + size / 2; centerY += stepY, row++) {
			float first = width - (row % 2) * stepX / 2;
			for (float centerX = first; centerX > from - size / 2; centerX -= stepX) {
				float shown = Math.clamp((centerX - from) / (to - from), 0, 1);
				float distance = (float) Math.hypot(centerX - lightX, centerY - lightY) / reach;
				float lit = distance < 1 ? (1 - distance) * (1 - distance) * light : 0;
				int left = Math.round(centerX * scale - pixels / 2f);
				int top = Math.round(centerY * scale - pixels / 2f);
				Area area = new Area(left, top, left + pixels, top + pixels);
				float visible = shown * canvas.opacity();
				if (lit > 0.01f) {
					quads.add(left, top, area.right(), area.bottom(), filled,
							Paint.of(Palette.PURPLE).fade(lit * 0.22f * visible), area);
				}
				Paint color = Paint.of(Palette.mix(0x12FFFFFF, Palette.PURPLE_LIGHT, lit * 0.9f)).fade(visible);
				if (!color.isInvisible()) {
					for (Area strip : strips) {
						quads.addPart(strip.move(left, top), drawn, color, area);
					}
				}
			}
		}
		canvas.add(quads);
	}
}
