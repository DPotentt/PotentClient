package io.github.dpotentt.potentclient.ui.draw;

import java.util.List;

/** A hexagon that stands on its tip, like the flask in the logo, with slightly round corners. */
final class Hexagon {
	private static final String PATH = "M9.75 2.3Q12 1 14.25 2.3L19.27 5.2Q21.53 6.5 21.53 9.1V14.9Q21.53 17.5 19.27 18.8"
			+ "L14.25 21.7Q12 23 9.75 21.7L4.73 18.8Q2.47 17.5 2.47 14.9V9.1Q2.47 6.5 4.73 5.2Z";
	private static final float GRID = 24;
	/** From one flat side to the other, compared to the height with the edge around it. */
	static final float WIDTH = 19.06f / GRID;

	private Hexagon() {
	}

	static Atlas.Cell filled(Atlas atlas, int pixels) {
		record Filled(int pixels) {
		}
		return atlas.cell(new Filled(pixels), () ->
				new Raster(pixels, pixels).fill(Outline.lines(PATH, pixels / GRID), pixels / GRID));
	}

	static Atlas.Cell drawn(Atlas atlas, int pixels, int line) {
		record Drawn(int pixels, int line) {
		}
		return atlas.cell(new Drawn(pixels, line), () -> line(pixels, line));
	}

	/** Lying on the floor, so it is lower than it is wide. @param line its thickness, or 0 for all of the area */
	static Atlas.Cell lying(Atlas atlas, int width, int height, int line) {
		record Lying(int width, int height, int line) {
		}
		return atlas.cell(new Lying(width, height, line), () -> {
			float scale = width / GRID;
			List<float[]> lines = Outline.lines(PATH, scale);
			for (float[] points : lines) {
				for (int i = 1; i < points.length; i += 2) {
					points[i] *= (float) height / width;
				}
			}
			Raster raster = new Raster(width, height);
			return line == 0 ? raster.fill(lines, scale) : raster.stroke(lines, scale, line / scale);
		});
	}

	static Raster line(int pixels, int line) {
		float scale = pixels / GRID;
		return new Raster(pixels, pixels).stroke(Outline.lines(PATH, scale), scale, line / scale);
	}

	/**
	 * The strips at the four sides of a drawn hexagon where its line is. The rest, nearly half of it, is empty, and in a
	 * background full of hexagons it is worth leaving out.
	 */
	static List<Area> strips(int pixels, int line) {
		float scale = pixels / GRID;
		int edge = line / 2 + 2;
		int left = Math.max(0, (int) (2.47f * scale) - edge);
		int right = Math.min(pixels, (int) (21.53f * scale) + 1 + edge);
		int innerLeft = (int) (4.73f * scale) + 1 + edge;
		int innerRight = (int) (19.27f * scale) - edge;
		int innerTop = (int) (5.2f * scale) + 1 + edge;
		int innerBottom = (int) (18.8f * scale) - edge;
		if (innerLeft >= innerRight || innerTop >= innerBottom) {
			return List.of(new Area(0, 0, pixels, pixels));
		}
		return List.of(new Area(left, 0, right, innerTop), new Area(left, innerBottom, right, pixels),
				new Area(left, innerTop, innerLeft, innerBottom), new Area(innerRight, innerTop, right, innerBottom));
	}
}
