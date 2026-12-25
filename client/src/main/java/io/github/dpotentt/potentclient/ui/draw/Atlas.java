package io.github.dpotentt.potentclient.ui.draw;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import java.util.HashMap;
import java.util.Map;
import java.util.function.IntBinaryOperator;
import java.util.function.Supplier;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.texture.DynamicAtlasTree;
import net.minecraft.client.renderer.texture.DynamicAtlasTreeSlot;

/** One picture on the graphics card with every shape in it, each drawn when it is first needed in a size. */
final class Atlas {
	private static final int SIZE = 1024;
	/** Clear pixels around each shape, so that its edges stay clean. */
	private static final int MARGIN = 1;

	/** Where a shape is in the picture. */
	record Cell(float left, float top, float right, float bottom) {
		/** The middle of the last pixels, to be stretched along an edge. */
		Cell lastColumn() {
			float x = this.right - 0.5f / SIZE;
			return new Cell(x, this.top, x, this.bottom);
		}

		/** A piece of the shape, from 0 to 1 in both directions. */
		Cell part(float x0, float y0, float x1, float y1) {
			float width = this.right - this.left;
			float height = this.bottom - this.top;
			return new Cell(this.left + width * x0, this.top + height * y0, this.left + width * x1, this.top + height * y1);
		}

		Cell lastRow() {
			float y = this.bottom - 0.5f / SIZE;
			return new Cell(this.left, y, this.right, y);
		}
	}

	private final GpuTexture texture;
	private final TextureSetup setup;
	private final Map<Object, Cell> cells = new HashMap<>();
	private DynamicAtlasTree places;
	private Cell white;
	private boolean full;

	Atlas() {
		GpuDevice device = RenderSystem.getDevice();
		this.texture = device.createTexture(() -> "Potent Client shapes",
				GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING, GpuFormat.RGBA8_UNORM, SIZE, SIZE, 1, 1);
		this.setup = TextureSetup.singleTexture(device.createTextureView(this.texture),
				RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
		this.clear();
	}

	TextureSetup setup() {
		return this.setup;
	}

	/** For plain areas. */
	Cell white() {
		return this.white;
	}

	/** @param key says which shape it is, and how large */
	Cell cell(Object key, Supplier<Raster> shape) {
		Cell cell = this.cells.get(key);
		if (cell == null) {
			cell = this.add(shape.get());
			this.cells.put(key, cell);
		}
		return cell;
	}

	/** Like {@link #cell}, but with colours of its own. */
	Cell picture(Object key, int size, Supplier<int[]> pixels) {
		Cell cell = this.cells.get(key);
		if (cell == null) {
			int[] colors = pixels.get();
			cell = this.add(size, size, (x, y) -> colors[y * size + x]);
			this.cells.put(key, cell);
		}
		return cell;
	}

	/** Starts again if there was no more room. Call this before the first shape of a frame. */
	void makeRoom() {
		if (this.full) {
			this.clear();
		}
	}

	void clear() {
		this.cells.clear();
		this.places = new DynamicAtlasTree(0, 0, SIZE, SIZE);
		this.full = false;
		Cell area = this.add(new Raster(4, 4).shape((x, y) -> 1));
		float x = (area.left + area.right) / 2;
		float y = (area.top + area.bottom) / 2;
		this.white = new Cell(x, y, x, y);
	}

	private Cell add(Raster shape) {
		return this.add(shape.width, shape.height, (x, y) -> Math.round(shape.at(x, y) * 255) << 24 | 0xFFFFFF);
	}

	private Cell add(int innerWidth, int innerHeight, IntBinaryOperator color) {
		int width = innerWidth + 2 * MARGIN;
		int height = innerHeight + 2 * MARGIN;
		DynamicAtlasTreeSlot place = this.places.insert(width, height, 0);
		if (place == null) {
			this.full = true;
			return new Cell(0, 0, 0, 0);
		}
		try (NativeImage image = new NativeImage(width, height, true)) {
			for (int y = 0; y < innerHeight; y++) {
				for (int x = 0; x < innerWidth; x++) {
					image.setPixel(x + MARGIN, y + MARGIN, color.applyAsInt(x, y));
				}
			}
			image.writeToGpuTexture(RenderSystem.getDevice().createCommandEncoder(), this.texture, 0, 0, place.x(), place.y());
		}
		float left = place.x() + MARGIN;
		float top = place.y() + MARGIN;
		return new Cell(left / SIZE, top / SIZE, (left + innerWidth) / SIZE, (top + innerHeight) / SIZE);
	}
}
