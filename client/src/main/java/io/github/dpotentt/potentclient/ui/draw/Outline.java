package io.github.dpotentt.potentclient.ui.draw;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Reads the path language of SVG, so that an icon is the same text here as in the launcher. */
final class Outline {
	private final String path;
	private final float scale;
	private final List<float[]> lines = new ArrayList<>();
	private float[] line = new float[32];
	private int length;
	private int at;
	private float x;
	private float y;
	private float startX;
	private float startY;
	/** The second handle of the last curve, which the next one can mirror. */
	private float handleX;
	private float handleY;

	private Outline(String path, float scale) {
		this.path = path;
		this.scale = scale;
	}

	/**
	 * @param scale how many pixels one unit of the path will have, which decides how finely curves are divided
	 * @return lines in the path's own units, each as x, y, x, y and so on; a closed one ends where it began
	 */
	static List<float[]> lines(String path, float scale) {
		return new Outline(path, scale).read();
	}

	private List<float[]> read() {
		char command = 0;
		char before = 0;
		while (this.more()) {
			if (Character.isLetter(this.path.charAt(this.at))) {
				command = this.path.charAt(this.at++);
			} else if (command == 'M') {
				command = 'L';
			} else if (command == 'm') {
				command = 'l';
			}
			boolean relative = Character.isLowerCase(command);
			float fromX = relative ? this.x : 0;
			float fromY = relative ? this.y : 0;
			char kind = Character.toUpperCase(command);
			switch (kind) {
				case 'M' -> this.start(fromX + this.number(), fromY + this.number());
				case 'L' -> this.lineTo(fromX + this.number(), fromY + this.number());
				case 'H' -> this.lineTo(fromX + this.number(), this.y);
				case 'V' -> this.lineTo(this.x, fromY + this.number());
				case 'C' -> this.curve(fromX + this.number(), fromY + this.number(),
						fromX + this.number(), fromY + this.number(), fromX + this.number(), fromY + this.number());
				case 'S' -> {
					boolean mirror = before == 'C' || before == 'S';
					this.curve(mirror ? 2 * this.x - this.handleX : this.x, mirror ? 2 * this.y - this.handleY : this.y,
							fromX + this.number(), fromY + this.number(), fromX + this.number(), fromY + this.number());
				}
				case 'Q' -> this.simpleCurve(fromX + this.number(), fromY + this.number(),
						fromX + this.number(), fromY + this.number());
				case 'T' -> {
					boolean mirror = before == 'Q' || before == 'T';
					this.simpleCurve(mirror ? 2 * this.x - this.handleX : this.x, mirror ? 2 * this.y - this.handleY : this.y,
							fromX + this.number(), fromY + this.number());
				}
				case 'A' -> this.arc(this.number(), this.number(), this.number(), this.number() != 0, this.number() != 0,
						fromX + this.number(), fromY + this.number());
				case 'Z' -> {
					this.lineTo(this.startX, this.startY);
					this.finish();
				}
				default -> throw new IllegalArgumentException("'" + command + "' at " + this.at + " in " + this.path);
			}
			before = kind;
		}
		this.finish();
		return this.lines;
	}

	private void start(float x, float y) {
		this.finish();
		this.x = this.startX = x;
		this.y = this.startY = y;
	}

	private void lineTo(float x, float y) {
		if (this.length == 0) {
			this.add(this.x, this.y);
		}
		this.add(x, y);
		this.x = x;
		this.y = y;
	}

	private void curve(float x1, float y1, float x2, float y2, float x3, float y3) {
		float x0 = this.x;
		float y0 = this.y;
		int steps = this.steps(Math.hypot(x1 - x0, y1 - y0) + Math.hypot(x2 - x1, y2 - y1) + Math.hypot(x3 - x2, y3 - y2));
		for (int step = 1; step <= steps; step++) {
			float t = (float) step / steps;
			float s = 1 - t;
			float a = s * s * s;
			float b = 3 * s * s * t;
			float c = 3 * s * t * t;
			float d = t * t * t;
			this.lineTo(a * x0 + b * x1 + c * x2 + d * x3, a * y0 + b * y1 + c * y2 + d * y3);
		}
		this.handleX = x2;
		this.handleY = y2;
	}

	/** The kind with only one handle. */
	private void simpleCurve(float handleX, float handleY, float toX, float toY) {
		this.curve(this.x + (handleX - this.x) * 2 / 3, this.y + (handleY - this.y) * 2 / 3,
				toX + (handleX - toX) * 2 / 3, toY + (handleY - toY) * 2 / 3, toX, toY);
		this.handleX = handleX;
		this.handleY = handleY;
	}

	/** From the end points to the centre: https://www.w3.org/TR/SVG11/implnote.html#ArcConversionEndpointToCenter */
	private void arc(double radiusX, double radiusY, double turned, boolean large, boolean clockwise, float toX, float toY) {
		double cos = Math.cos(Math.toRadians(turned));
		double sin = Math.sin(Math.toRadians(turned));
		double halfX = (this.x - toX) / 2;
		double halfY = (this.y - toY) / 2;
		double px = cos * halfX + sin * halfY;
		double py = cos * halfY - sin * halfX;
		// Radii that are too small to reach both points grow until they do.
		double reach = Math.sqrt(px * px / (radiusX * radiusX) + py * py / (radiusY * radiusY));
		double rx = radiusX * Math.max(1, reach);
		double ry = radiusY * Math.max(1, reach);
		double distance = rx * rx * py * py + ry * ry * px * px;
		double offset = Math.sqrt(Math.max(0, rx * rx * ry * ry / distance - 1)) * (large == clockwise ? -1 : 1);
		double centerX = offset * rx * py / ry;
		double centerY = -offset * ry * px / rx;
		double from = Math.atan2((py - centerY) / ry, (px - centerX) / rx);
		double turn = Math.atan2((-py - centerY) / ry, (-px - centerX) / rx) - from;
		if (clockwise && turn < 0) {
			turn += 2 * Math.PI;
		} else if (!clockwise && turn > 0) {
			turn -= 2 * Math.PI;
		}

		double middleX = (this.x + toX) / 2 + cos * centerX - sin * centerY;
		double middleY = (this.y + toY) / 2 + sin * centerX + cos * centerY;
		int steps = this.steps(Math.abs(turn) * Math.max(rx, ry));
		for (int step = 1; step < steps; step++) {
			double angle = from + turn * step / steps;
			double ex = rx * Math.cos(angle);
			double ey = ry * Math.sin(angle);
			this.lineTo((float) (middleX + cos * ex - sin * ey), (float) (middleY + sin * ex + cos * ey));
		}
		this.lineTo(toX, toY);
	}

	/** Enough for lines that stay within a tenth of a pixel of the curve. */
	private int steps(double length) {
		return Math.max(2, (int) Math.ceil(1.6 * Math.sqrt(length * this.scale)));
	}

	private void add(float x, float y) {
		if (this.length == this.line.length) {
			this.line = Arrays.copyOf(this.line, this.length * 2);
		}
		this.line[this.length++] = x;
		this.line[this.length++] = y;
	}

	private void finish() {
		if (this.length > 0) {
			this.lines.add(Arrays.copyOf(this.line, this.length));
			this.length = 0;
		}
	}

	private boolean more() {
		while (this.at < this.path.length() && (this.path.charAt(this.at) == ' ' || this.path.charAt(this.at) == ',')) {
			this.at++;
		}
		return this.at < this.path.length();
	}

	/** Numbers need no space between them where a sign or a second point starts the next one. */
	private float number() {
		if (!this.more()) {
			throw new IllegalArgumentException("A number is missing at the end of " + this.path);
		}
		int from = this.at;
		boolean point = false;
		while (this.at < this.path.length()) {
			char c = this.path.charAt(this.at);
			if (c == '.' && !point) {
				point = true;
			} else if (!(c >= '0' && c <= '9') && !(c == '-' && this.at == from)) {
				break;
			}
			this.at++;
		}
		return Float.parseFloat(this.path.substring(from, this.at));
	}
}
