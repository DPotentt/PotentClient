package io.github.dpotentt.potentclient.ui.draw;

import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.Arrays;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import org.joml.Matrix3x2f;
import org.jspecify.annotations.Nullable;

/**
 * Shapes from the atlas that are drawn together. The game sorts everything on the screen into layers by what
 * covers what, so a card counts as one thing here and not as the fifteen pieces it is made of.
 */
final class Quads implements GuiElementRenderState {
	private static final int NUMBERS = 8;
	private static final int CORNERS = 4;

	private final Matrix3x2f pose;
	private final TextureSetup texture;
	private final @Nullable ScreenRectangle clip;
	private float[] places = new float[16 * NUMBERS];
	private int[] colors = new int[16 * CORNERS];
	private int count;
	private int left = Integer.MAX_VALUE;
	private int top = Integer.MAX_VALUE;
	private int right = Integer.MIN_VALUE;
	private int bottom = Integer.MIN_VALUE;
	private @Nullable ScreenRectangle bounds;

	Quads(Matrix3x2f pose, TextureSetup texture, @Nullable ScreenRectangle clip) {
		this.pose = pose;
		this.texture = texture;
		this.clip = clip;
	}

	/**
	 * @param cell  what to draw; mirrored where the place's left and right, or top and bottom, are swapped
	 * @param paint its colours, spread over {@code whole}
	 */
	void add(int x0, int y0, int x1, int y1, Atlas.Cell cell, Paint paint, Area whole) {
		if (x0 == x1 || y0 == y1) {
			return;
		}
		if (this.count * NUMBERS == this.places.length) {
			this.places = Arrays.copyOf(this.places, this.places.length * 2);
			this.colors = Arrays.copyOf(this.colors, this.colors.length * 2);
		}
		boolean mirrorX = x0 > x1;
		boolean mirrorY = y0 > y1;
		int l = Math.min(x0, x1);
		int r = Math.max(x0, x1);
		int t = Math.min(y0, y1);
		int b = Math.max(y0, y1);
		int place = this.count * NUMBERS;
		this.places[place] = l;
		this.places[place + 1] = t;
		this.places[place + 2] = r;
		this.places[place + 3] = b;
		this.places[place + 4] = mirrorX ? cell.right() : cell.left();
		this.places[place + 5] = mirrorY ? cell.bottom() : cell.top();
		this.places[place + 6] = mirrorX ? cell.left() : cell.right();
		this.places[place + 7] = mirrorY ? cell.top() : cell.bottom();
		int color = this.count * CORNERS;
		this.colors[color] = Theme.of(paint.at(whole.across(l), whole.down(t)));
		this.colors[color + 1] = Theme.of(paint.at(whole.across(l), whole.down(b)));
		this.colors[color + 2] = Theme.of(paint.at(whole.across(r), whole.down(b)));
		this.colors[color + 3] = Theme.of(paint.at(whole.across(r), whole.down(t)));
		this.count++;
		this.left = Math.min(this.left, l);
		this.top = Math.min(this.top, t);
		this.right = Math.max(this.right, r);
		this.bottom = Math.max(this.bottom, b);
	}

	/** Draws only a piece of a shape. @param part of the place {@code whole} where all of it would be */
	void addPart(Area part, Atlas.Cell cell, Paint paint, Area whole) {
		this.add(part.left(), part.top(), part.right(), part.bottom(), cell.part(whole.across(part.left()), whole.down(part.top()),
				whole.across(part.right()), whole.down(part.bottom())), paint, whole);
	}

	/** @return whether any of it is on the screen */
	boolean finish() {
		if (this.count == 0) {
			return false;
		}
		ScreenRectangle all = new ScreenRectangle(this.left, this.top, this.right - this.left, this.bottom - this.top)
				.transformMaxBounds(this.pose);
		this.bounds = this.clip == null ? all : this.clip.intersection(all);
		return this.bounds != null;
	}

	@Override
	public void buildVertices(VertexConsumer vertices) {
		for (int i = 0; i < this.count; i++) {
			int place = i * NUMBERS;
			int color = i * CORNERS;
			float x0 = this.places[place];
			float y0 = this.places[place + 1];
			float x1 = this.places[place + 2];
			float y1 = this.places[place + 3];
			float u0 = this.places[place + 4];
			float v0 = this.places[place + 5];
			float u1 = this.places[place + 6];
			float v1 = this.places[place + 7];
			vertices.addVertexWith2DPose(this.pose, x0, y0).setUv(u0, v0).setColor(this.colors[color]);
			vertices.addVertexWith2DPose(this.pose, x0, y1).setUv(u0, v1).setColor(this.colors[color + 1]);
			vertices.addVertexWith2DPose(this.pose, x1, y1).setUv(u1, v1).setColor(this.colors[color + 2]);
			vertices.addVertexWith2DPose(this.pose, x1, y0).setUv(u1, v0).setColor(this.colors[color + 3]);
		}
	}

	@Override
	public GuiPipeline pipeline() {
		return GuiPipeline.TEXTURED;
	}

	@Override
	public TextureSetup textureSetup() {
		return this.texture;
	}

	@Override
	public @Nullable ScreenRectangle scissorArea() {
		return this.clip;
	}

	@Override
	public @Nullable ScreenRectangle bounds() {
		return this.bounds;
	}
}
