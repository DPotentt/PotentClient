package io.github.dpotentt.potentclient.ui.draw;

import com.mojang.blaze3d.platform.NativeImage;
import java.io.IOException;
import java.io.InputStream;

/** A picture from a file, such as the icon of a mod. It can be read on any thread. */
public final class Picture {
	/** Larger ones are made smaller at once, because some mods bring icons that would fill the screen. */
	private static final int LARGEST = 160;

	private final int width;
	private final int height;
	private final int[] pixels;

	Picture(int width, int height, int[] pixels) {
		this.width = width;
		this.height = height;
		this.pixels = pixels;
	}

	/** @param file a PNG */
	public static Picture read(InputStream file) throws IOException {
		try (NativeImage image = NativeImage.read(file)) {
			Picture whole = new Picture(image.getWidth(), image.getHeight(), image.getPixels());
			int longer = Math.max(whole.width, whole.height);
			return longer <= LARGEST ? whole : new Picture(LARGEST, LARGEST, whole.scaled(LARGEST));
		}
	}

	/** Fits it into a square. Every new pixel is the average of the part of the picture that it covers. */
	int[] scaled(int size) {
		int[] result = new int[size * size];
		float step = (float) Math.max(this.width, this.height) / size;
		float left = (size * step - this.width) / 2;
		float top = (size * step - this.height) / 2;
		for (int y = 0; y < size; y++) {
			for (int x = 0; x < size; x++) {
				result[y * size + x] = this.average(x * step - left, y * step - top, step);
			}
		}
		return result;
	}

	private int average(float left, float top, float size) {
		float alpha = 0;
		float red = 0;
		float green = 0;
		float blue = 0;
		int lastX = Math.min(this.width - 1, (int) Math.ceil(left + size) - 1);
		int lastY = Math.min(this.height - 1, (int) Math.ceil(top + size) - 1);
		for (int y = Math.max(0, (int) Math.floor(top)); y <= lastY; y++) {
			float high = Math.min(y + 1, top + size) - Math.max(y, top);
			for (int x = Math.max(0, (int) Math.floor(left)); x <= lastX; x++) {
				float wide = Math.min(x + 1, left + size) - Math.max(x, left);
				int pixel = this.pixels[y * this.width + x];
				// Clear pixels have a colour too, which must not show.
				float weight = Math.max(0, high * wide) * (pixel >>> 24);
				alpha += weight;
				red += weight * (pixel >> 16 & 0xFF);
				green += weight * (pixel >> 8 & 0xFF);
				blue += weight * (pixel & 0xFF);
			}
		}
		if (alpha == 0) {
			return 0;
		}
		int a = Math.min(255, Math.round(alpha / (size * size)));
		return a << 24 | Math.round(red / alpha) << 16 | Math.round(green / alpha) << 8 | Math.round(blue / alpha);
	}
}
