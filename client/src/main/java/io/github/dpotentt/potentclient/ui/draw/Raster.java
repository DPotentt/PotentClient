package io.github.dpotentt.potentclient.ui.draw;

import java.util.List;

/** Turns shapes into pixels: how much of each one is covered, from 0 to 1. */
final class Raster {
	final int width;
	final int height;
	private final float[] covered;

	Raster(int width, int height) {
		this.width = width;
		this.height = height;
		this.covered = new float[width * height];
	}

	float at(int x, int y) {
		return this.covered[y * this.width + x];
	}

	/** Draws lines with round ends and corners. The lines are in units, and a unit has {@code scale} pixels. */
	Raster stroke(List<float[]> lines, float scale, float thickness) {
		float half = thickness * scale / 2;
		float[] distances = this.distances(lines, scale, half + 1);
		for (int i = 0; i < this.covered.length; i++) {
			this.cover(i, half - distances[i] + 0.5f);
		}
		return this;
	}

	/** Fills the inside of closed lines. */
	Raster fill(List<float[]> lines, float scale) {
		float[] distances = this.distances(lines, scale, 1);
		for (int y = 0; y < this.height; y++) {
			for (int x = 0; x < this.width; x++) {
				int i = y * this.width + x;
				boolean inside = inside(lines, (x + 0.5f) / scale, (y + 0.5f) / scale);
				this.cover(i, inside ? 0.5f + distances[i] : 0.5f - distances[i]);
			}
		}
		return this;
	}

	/** Any other shape, given by how far inside it a point is, in pixels. */
	Raster shape(Shape shape) {
		for (int y = 0; y < this.height; y++) {
			for (int x = 0; x < this.width; x++) {
				this.cover(y * this.width + x, shape.inside(x + 0.5f, y + 0.5f) + 0.5f);
			}
		}
		return this;
	}

	@FunctionalInterface
	interface Shape {
		/** @return negative outside */
		float inside(float x, float y);
	}

	private void cover(int i, float amount) {
		this.covered[i] = Math.max(this.covered[i], Math.clamp(amount, 0, 1));
	}

	/** How far each pixel is from the nearest line, as far as that is less than {@code reach}. */
	private float[] distances(List<float[]> lines, float scale, float reach) {
		float[] squares = new float[this.covered.length];
		java.util.Arrays.fill(squares, reach * reach);
		for (float[] line : lines) {
			for (int i = 0; i + 3 < line.length; i += 2) {
				this.near(squares, line[i] * scale, line[i + 1] * scale, line[i + 2] * scale, line[i + 3] * scale, reach);
			}
		}
		for (int i = 0; i < squares.length; i++) {
			squares[i] = (float) Math.sqrt(squares[i]);
		}
		return squares;
	}

	private void near(float[] squares, float x0, float y0, float x1, float y1, float reach) {
		int left = Math.max(0, (int) Math.floor(Math.min(x0, x1) - reach));
		int right = Math.min(this.width - 1, (int) Math.ceil(Math.max(x0, x1) + reach));
		int top = Math.max(0, (int) Math.floor(Math.min(y0, y1) - reach));
		int bottom = Math.min(this.height - 1, (int) Math.ceil(Math.max(y0, y1) + reach));
		float dx = x1 - x0;
		float dy = y1 - y0;
		float square = dx * dx + dy * dy;
		for (int y = top; y <= bottom; y++) {
			for (int x = left; x <= right; x++) {
				float px = x + 0.5f - x0;
				float py = y + 0.5f - y0;
				float along = square == 0 ? 0 : Math.clamp((px * dx + py * dy) / square, 0, 1);
				px -= along * dx;
				py -= along * dy;
				int i = y * this.width + x;
				squares[i] = Math.min(squares[i], px * px + py * py);
			}
		}
	}

	/** Counts how often the lines wind around the point. */
	private static boolean inside(List<float[]> lines, float x, float y) {
		int turns = 0;
		for (float[] line : lines) {
			for (int i = 0; i + 3 < line.length; i += 2) {
				float y0 = line[i + 1];
				float y1 = line[i + 3];
				if (y0 <= y != y1 <= y && line[i] + (y - y0) / (y1 - y0) * (line[i + 2] - line[i]) > x) {
					turns += y1 > y0 ? 1 : -1;
				}
			}
		}
		return turns != 0;
	}
}
