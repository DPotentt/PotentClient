package io.github.dpotentt.potentclient.ui.draw;

import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.renderer.state.gui.GuiTextRenderState;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Util;
import net.minecraft.world.entity.player.PlayerSkin;
import org.joml.Matrix3x2f;
import org.jspecify.annotations.Nullable;

/**
 * Draws the interface: soft corners, thin lines, smooth letters and icons. Everything is measured in the game's
 * GUI pixels and placed on whole real pixels, so it is sharp at every GUI scale. It all goes through the game's
 * own GUI pipeline, without shaders of its own, so it works with every graphics backend.
 */
public final class Canvas {
	private static final Fonts FONTS = new Fonts();
	private static @Nullable Atlas atlas;
	private static int preparedFor;
	private static @Nullable Canvas current;

	private final GuiGraphicsExtractor graphics;
	private final Atlas shapes;
	private final long frameTime = Util.getNanos();
	/** Real pixels for one unit: the GUI scale, or more or less inside of {@link #zoom}. */
	private float scale;
	private float opacity = 1;

	private Canvas(GuiGraphicsExtractor graphics) {
		this.graphics = graphics;
		int guiScale = Minecraft.getInstance().getWindow().getGuiScale();
		this.scale = guiScale;
		prepare(guiScale);
		if (atlas == null) {
			atlas = new Atlas();
		} else {
			atlas.makeRoom();
		}
		this.shapes = atlas;
	}

	/** Shapes and letters are drawn for one GUI scale. */
	private static void prepare(int scale) {
		if (preparedFor != scale) {
			preparedFor = scale;
			FONTS.clear();
			if (atlas != null) {
				atlas.clear();
			}
		}
	}

	/** Letters for one of the game's own text fields. They only fit the GUI scale that is set at the moment. */
	public static Font typingFont(Type type) {
		int scale = Minecraft.getInstance().getWindow().getGuiScale();
		prepare(scale);
		return FONTS.typing(type, scale);
	}

	/** How wide a text will be, to arrange a screen before it is drawn. */
	public static float measure(Type type, Component text) {
		int scale = Minecraft.getInstance().getWindow().getGuiScale();
		prepare(scale);
		return width(type, text.getVisualOrderText(), scale);
	}

	/** The game makes new graphics for every frame, and everything in one frame shares a canvas. */
	public static Canvas of(GuiGraphicsExtractor graphics) {
		if (current == null || current.graphics != graphics) {
			current = new Canvas(graphics);
		}
		return current;
	}

	public GuiGraphicsExtractor graphics() {
		return this.graphics;
	}

	long frameTime() {
		return this.frameTime;
	}

	/** One real pixel, or two on screens where one would hardly be visible. */
	public float hairline() {
		return (float) this.line() / this.scale;
	}

	private int line() {
		return Math.max(1, (int) (this.scale / 3));
	}

	/** The next place on the grid of real pixels. */
	public float snap(float position) {
		return Math.round(position * this.scale) / this.scale;
	}

	/** Moves what is drawn next, until {@link #moveBack}. */
	public void move(float x, float y) {
		this.graphics.pose().pushMatrix().translate(this.snap(x), this.snap(y));
	}

	public void moveBack() {
		this.graphics.pose().popMatrix();
	}

	/**
	 * Draws what comes next larger or smaller, from a new corner, until {@link #backTo} or {@link #zoomBack}. Shapes and
	 * letters are made for exactly this size, so they stay sharp. The game's own ways to draw follow as well.
	 *
	 * @return what zoomBack wants to know
	 */
	public float zoom(float x, float y, float factor) {
		this.graphics.pose().pushMatrix().translate(this.snap(x), this.snap(y)).scale(factor);
		float before = this.scale;
		this.scale *= factor;
		return before;
	}

	public void zoomBack(float before) {
		this.graphics.pose().popMatrix();
		this.scale = before;
	}

	/** Where, how large and how visible something is drawn. */
	public static final class Mark {
		private final Matrix3x2f pose;
		private final @Nullable ScreenRectangle clip;
		private final float scale;
		private final float opacity;

		private Mark(Canvas canvas) {
			this.pose = new Matrix3x2f(canvas.graphics.pose());
			this.clip = canvas.graphics.scissorStack.peek();
			this.scale = canvas.scale;
			this.opacity = canvas.opacity;
		}
	}

	/** Remembers how things are, before other code draws that may fail halfway. Not between move and moveBack. */
	public Mark mark() {
		return new Mark(this);
	}

	/** Makes everything as it was, whatever has been done since. */
	public void backTo(Mark mark) {
		this.graphics.pose().clear().set(mark.pose);
		while (this.graphics.scissorStack.peek() != mark.clip) {
			this.graphics.scissorStack.pop();
		}
		this.scale = mark.scale;
		this.opacity = mark.opacity;
	}

	/** Makes everything fainter that is drawn next. @return the value to give to {@link #opacity} afterwards */
	public float fade(float alpha) {
		float before = this.opacity;
		this.opacity *= alpha;
		return before;
	}

	public void opacity(float opacity) {
		this.opacity = opacity;
	}

	/** Hides what is drawn outside of an area, until {@link #unclip}. */
	public void clip(int x, int y, int width, int height) {
		this.graphics.enableScissor(x, y, x + width, y + height);
	}

	public void unclip() {
		this.graphics.disableScissor();
	}

	/** What is drawn next covers everything from before. */
	public void above() {
		this.graphics.nextStratum();
	}

	public void fill(float x, float y, float width, float height, int color) {
		this.fill(x, y, width, height, Paint.of(color));
	}

	public void fill(float x, float y, float width, float height, Paint paint) {
		this.box(x, y, width, height, 0, paint);
	}

	/** @param radius of the corners; half the height makes the ends round */
	public void box(float x, float y, float width, float height, float radius, int color) {
		this.box(x, y, width, height, radius, Paint.of(color));
	}

	public void box(float x, float y, float width, float height, float radius, Paint paint) {
		Area area = this.area(x, y, width, height);
		Quads quads = this.quads();
		this.fill(quads, area, this.corner(area, radius), paint.fade(this.opacity));
		this.add(quads);
	}

	/** Only the thin line around a box. */
	public void frame(float x, float y, float width, float height, float radius, int color) {
		Area area = this.area(x, y, width, height);
		Quads quads = this.quads();
		this.frame(quads, area, this.corner(area, radius), this.line(), Paint.of(color).fade(this.opacity));
		this.add(quads);
	}

	/** A circle that is empty in the middle. @param radius up to its outer edge */
	public void ring(float centerX, float centerY, float radius, float thickness, int color) {
		Area area = this.area(centerX - radius, centerY - radius, 2 * radius, 2 * radius);
		Quads quads = this.quads();
		this.frame(quads, area, this.corner(area, radius), Math.max(1, Math.round(thickness * this.scale)), Paint.of(color).fade(this.opacity));
		this.add(quads);
	}

	/** @param from where it begins, from 0 for the left edge to 1 for the right one */
	public void stencil(Stencil stencil, float x, float y, float size, float from, float to, int color) {
		Quads quads = this.quads();
		Atlas.Cell white = this.shapes.white();
		Paint paint = Paint.of(color).fade(this.opacity);
		float pixel = size / stencil.size();
		for (Stencil.Row row : stencil.rows()) {
			float left = Math.max(row.left(), from * stencil.size());
			float right = Math.min(row.right(), to * stencil.size());
			if (left < right) {
				Area area = this.area(x + left * pixel, y + row.y() * pixel, (right - left) * pixel, pixel);
				quads.add(area.left(), area.top(), area.right(), area.bottom(), white, paint, area);
			}
		}
		this.add(quads);
	}

	/** A box with a thin line around it. */
	public void card(float x, float y, float width, float height, float radius, int fill, int line) {
		this.card(x, y, width, height, radius, Paint.of(fill), Paint.of(line));
	}

	public void card(float x, float y, float width, float height, float radius, Paint fill, Paint line) {
		Area area = this.area(x, y, width, height);
		int corner = this.corner(area, radius);
		Quads quads = this.quads();
		this.fill(quads, area, corner, fill.fade(this.opacity));
		this.frame(quads, area, corner, this.line(), line.fade(this.opacity));
		this.add(quads);
	}

	/**
	 * A box with a line around it and a raised edge inside of that, as in Minecraft. Both are as thick as a pixel of the
	 * game's own pictures.
	 *
	 * @param light of the edge at the top and left
	 * @param dark  of the edge at the bottom and right
	 */
	public void raised(float x, float y, float width, float height, int fill, int line, int light, int dark) {
		Area all = this.area(x, y, width, height);
		int pixel = Math.max(1, Math.round(this.scale));
		Quads quads = this.quads();
		this.edges(quads, all, pixel, line, line);
		Area inner = all.grow(-pixel);
		this.edges(quads, inner, pixel, light, dark);
		Area middle = inner.grow(-pixel);
		quads.add(middle.left(), middle.top(), middle.right(), middle.bottom(), this.shapes.white(), Paint.of(fill).fade(this.opacity), middle);
		this.add(quads);
	}

	private void edges(Quads quads, Area area, int pixel, int light, int dark) {
		Atlas.Cell white = this.shapes.white();
		Paint first = Paint.of(light).fade(this.opacity);
		Paint second = Paint.of(dark).fade(this.opacity);
		quads.add(area.left(), area.top(), area.right(), area.top() + pixel, white, first, area);
		quads.add(area.left(), area.top() + pixel, area.left() + pixel, area.bottom(), white, first, area);
		quads.add(area.left() + pixel, area.bottom() - pixel, area.right(), area.bottom(), white, second, area);
		quads.add(area.right() - pixel, area.top() + pixel, area.right(), area.bottom() - pixel, white, second, area);
	}

	/** Soft light or shadow around a box. @param reach how far it can be seen */
	public void glow(float x, float y, float width, float height, float radius, float reach, int color) {
		Area box = this.area(x, y, width, height);
		int round = this.corner(box, radius);
		int spread = Math.max(1, Math.round(reach * this.scale));
		int size = round + spread;
		record Glow(int round, int spread) {
		}
		Atlas.Cell corner = this.shapes.cell(new Glow(round, spread), () -> new Raster(size, size).shape((px, py) -> {
			float outside = ((float) Math.hypot(size - px, size - py) - round) / spread;
			float left = 1 - Math.clamp(outside, 0, 1);
			return left * left - 0.5f;
		}));
		// Where the corner ends, it goes on unchanged along the edges.
		Atlas.Cell upright = corner.lastColumn();
		Atlas.Cell level = corner.lastRow();
		Area all = box.grow(spread);
		Paint paint = Paint.of(color).fade(this.opacity);
		Quads quads = this.quads();
		this.corners(quads, all, size, corner, paint);
		quads.add(all.left() + size, all.top(), all.right() - size, all.top() + size, upright, paint, all);
		quads.add(all.left() + size, all.bottom(), all.right() - size, all.bottom() - size, upright, paint, all);
		quads.add(all.left(), all.top() + size, all.left() + size, all.bottom() - size, level, paint, all);
		quads.add(all.right(), all.top() + size, all.right() - size, all.bottom() - size, level, paint, all);
		quads.add(all.left() + size, all.top() + size, all.right() - size, all.bottom() - size, this.shapes.white(), paint, all);
		this.add(quads);
	}

	/** @param size the height and the width of the square that the icon fills */
	public void icon(Icon icon, float centerX, float centerY, float size, int color) {
		int pixels = Math.round(size * this.scale);
		record Drawn(Icon icon, int pixels) {
		}
		this.picture(this.shapes.cell(new Drawn(icon, pixels), () -> icon.draw(pixels)),
				centerX, centerY, pixels, pixels, Paint.of(color));
	}

	/** The shape that everything in Potent Client is built from. @param height from tip to tip */
	public void hexagon(float centerX, float centerY, float height, Paint fill, Paint line) {
		int pixels = Math.round(height * this.scale);
		if (!fill.isInvisible()) {
			this.picture(Hexagon.filled(this.shapes, pixels), centerX, centerY, pixels, pixels, fill);
		}
		if (!line.isInvisible()) {
			this.picture(Hexagon.drawn(this.shapes, pixels, this.line()), centerX, centerY, pixels, pixels, line);
		}
	}

	/** A hexagon that lies on the floor. @param height how much of it can be seen from the side */
	public void floor(float centerX, float centerY, float width, float height, Paint fill, Paint line) {
		int wide = Math.round(width * this.scale);
		int high = Math.round(height * this.scale);
		this.picture(Hexagon.lying(this.shapes, wide, high, 0), centerX, centerY, wide, high, fill);
		this.picture(Hexagon.lying(this.shapes, wide, high, this.line() + 1), centerX, centerY, wide, high, line);
	}

	/** Fits a picture into a square. @param radius of the square's corners */
	public void picture(Picture picture, float x, float y, float size, float radius) {
		int pixels = Math.round(size * this.scale);
		int corner = Math.round(radius * this.scale);
		record Shown(Picture picture, int pixels, int corner) {
		}
		Atlas.Cell cell = this.shapes.picture(new Shown(picture, pixels, corner), pixels, () -> {
			int[] colors = picture.scaled(pixels);
			for (int i = 0; i < colors.length; i++) {
				float px = Math.max(0, corner - Math.min(i % pixels + 0.5f, pixels - i % pixels - 0.5f));
				float py = Math.max(0, corner - Math.min(i / pixels + 0.5f, pixels - i / pixels - 0.5f));
				float inside = Math.clamp(corner - (float) Math.hypot(px, py) + 0.5f, 0, 1);
				if (corner > 0 && inside < 1) {
					colors[i] = Palette.fade(colors[i], inside);
				}
			}
			return colors;
		});
		// Its white isn't a colour, but means that nothing is changed.
		boolean menu = Theme.menu(false);
		this.picture(cell, x + size / 2, y + size / 2, pixels, pixels, Paint.of(Palette.WHITE));
		Theme.menu(menu);
	}

	/** The front of a player's head. @param size a multiple of 4 looks best, because it has 8 pixels on each side */
	public void face(PlayerSkin skin, float x, float y, int size) {
		int color = Palette.fade(Palette.WHITE, this.opacity);
		if (color >>> 24 != 0) {
			this.move(x, y);
			PlayerFaceExtractor.extractRenderState(this.graphics, skin, 0, 0, size, color);
			this.moveBack();
		}
	}


	/** Potent Client's logo: a flask with a star rising from it. */
	public void logo(float centerX, float centerY, float size) {
		int pixels = Math.round(size * this.scale);
		for (Logo part : Logo.values()) {
			this.picture(part.cell(this.shapes, pixels), centerX, centerY, pixels, pixels, Paint.of(part.color));
		}
	}

	private void picture(Atlas.Cell cell, float centerX, float centerY, int width, int height, Paint paint) {
		int left = Math.round(centerX * this.scale - width / 2f);
		int top = Math.round(centerY * this.scale - height / 2f);
		Area area = new Area(left, top, left + width, top + height);
		Quads quads = this.quads();
		quads.add(area.left(), area.top(), area.right(), area.bottom(), cell, paint.fade(this.opacity), area);
		this.add(quads);
	}

	public float width(Type type, Component text) {
		return this.width(type, text.getVisualOrderText());
	}

	public float width(Type type, FormattedCharSequence text) {
		return width(type, text, this.scale);
	}

	private static float width(Type type, FormattedCharSequence text, float scale) {
		Fonts.Choice choice = FONTS.choose(type, scale, text);
		return (float) choice.font().width(text) * choice.zoom() / scale;
	}

	/** @param middle the height at which the middle of the capital letters is */
	public void text(Type type, Component text, float x, float middle, int color) {
		this.text(type, text.getVisualOrderText(), x, middle, color);
	}

	public void text(Type type, FormattedCharSequence text, float x, float middle, int color) {
		int faded = Palette.fade(Theme.of(color), this.opacity);
		if (faded >>> 24 == 0) {
			return;
		}
		Fonts.Choice choice = FONTS.choose(type, this.scale, text);
		int baseline = Math.round(middle * this.scale + choice.capital() / 2);
		// The game puts the line that letters stand on seven units below the place it is given.
		Matrix3x2f pose = this.pose()
				.translate(Math.round(x * this.scale), baseline - 7 * choice.zoom())
				.scale(choice.zoom());
		this.graphics.guiRenderState.addText(new GuiTextRenderState(choice.font(), text, pose, 0, 0, faded, 0,
				false, false, this.graphics.scissorStack.peek()));
	}

	public void textRight(Type type, Component text, float right, float middle, int color) {
		this.text(type, text, right - this.width(type, text), middle, color);
	}

	public void textCentered(Type type, Component text, float center, float middle, int color) {
		this.textCentered(type, text.getVisualOrderText(), center, middle, color);
	}

	public void textCentered(Type type, FormattedCharSequence text, float center, float middle, int color) {
		this.text(type, text, center - this.width(type, text) / 2, middle, color);
	}

	/** Shortens a text that is too long. */
	public FormattedCharSequence fit(Type type, Component text, float width) {
		FormattedCharSequence whole = text.getVisualOrderText();
		if (this.width(type, whole) <= width) {
			return whole;
		}
		Fonts.Choice choice = FONTS.choose(type, this.scale, whole);
		int room = (int) (width * this.scale) / choice.zoom() - choice.font().width("…");
		String start = choice.font().plainSubstrByWidth(text.getString(), Math.max(0, room)).stripTrailing();
		return Component.literal(start + "…").withStyle(text.getStyle()).getVisualOrderText();
	}

	/** Divides a text into lines. */
	public List<FormattedCharSequence> wrap(Type type, FormattedText text, float width) {
		FormattedCharSequence whole = Language.getInstance().getVisualOrder(text);
		Fonts.Choice choice = FONTS.choose(type, this.scale, whole);
		return choice.font().split(text, Math.max(1, (int) (width * this.scale) / choice.zoom()));
	}

	/** From one line of a longer text to the next. */
	public float lineHeight(Type type) {
		return (float) Math.round(type.pixels(this.scale) * 1.4f) / this.scale;
	}

	/** From here on, one unit is one real pixel. */
	private Matrix3x2f pose() {
		return new Matrix3x2f(this.graphics.pose()).scale(1f / this.scale);
	}

	private Area area(float x, float y, float width, float height) {
		return new Area(Math.round(x * this.scale), Math.round(y * this.scale),
				Math.round((x + width) * this.scale), Math.round((y + height) * this.scale));
	}

	private int corner(Area area, float radius) {
		return Math.min(Math.round(radius * this.scale), Math.min(area.width(), area.height()) / 2);
	}

	Quads quads() {
		return new Quads(this.pose(), this.shapes.setup(), this.graphics.scissorStack.peek());
	}

	void add(Quads quads) {
		if (quads.finish()) {
			this.graphics.guiRenderState.addGuiElement(quads);
		}
	}

	private void fill(Quads quads, Area area, int corner, Paint paint) {
		if (paint.isInvisible() || area.width() <= 0 || area.height() <= 0) {
			return;
		}
		Atlas.Cell white = this.shapes.white();
		quads.add(area.left(), area.top() + corner, area.right(), area.bottom() - corner, white, paint, area);
		if (corner > 0) {
			record Round(int radius) {
			}
			Atlas.Cell round = this.shapes.cell(new Round(corner), () -> new Raster(corner, corner).shape(
					(x, y) -> corner - (float) Math.hypot(corner - x, corner - y)));
			this.corners(quads, area, corner, round, paint);
			quads.add(area.left() + corner, area.top(), area.right() - corner, area.top() + corner, white, paint, area);
			quads.add(area.left() + corner, area.bottom() - corner, area.right() - corner, area.bottom(), white, paint, area);
		}
	}

	private void frame(Quads quads, Area area, int corner, int line, Paint paint) {
		if (paint.isInvisible() || area.width() <= 0 || area.height() <= 0) {
			return;
		}
		Atlas.Cell white = this.shapes.white();
		int side = Math.max(corner, line);
		if (corner > 0) {
			record Bend(int radius, int line) {
			}
			Atlas.Cell bend = this.shapes.cell(new Bend(corner, line), () -> new Raster(corner, corner).shape((x, y) -> {
				float distance = (float) Math.hypot(corner - x, corner - y);
				return Math.min(corner - distance, distance - (corner - line));
			}));
			this.corners(quads, area, corner, bend, paint);
		}
		quads.add(area.left() + corner, area.top(), area.right() - corner, area.top() + line, white, paint, area);
		quads.add(area.left() + corner, area.bottom() - line, area.right() - corner, area.bottom(), white, paint, area);
		quads.add(area.left(), area.top() + side, area.left() + line, area.bottom() - side, white, paint, area);
		quads.add(area.right() - line, area.top() + side, area.right(), area.bottom() - side, white, paint, area);
	}

	/** One corner, turned to fit all four. */
	private void corners(Quads quads, Area area, int size, Atlas.Cell cell, Paint paint) {
		quads.add(area.left(), area.top(), area.left() + size, area.top() + size, cell, paint, area);
		quads.add(area.right(), area.top(), area.right() - size, area.top() + size, cell, paint, area);
		quads.add(area.left(), area.bottom(), area.left() + size, area.bottom() - size, cell, paint, area);
		quads.add(area.right(), area.bottom(), area.right() - size, area.bottom() - size, cell, paint, area);
	}

	Atlas shapes() {
		return this.shapes;
	}

	public float scale() {
		return this.scale;
	}

	/** Real pixels for one unit. Texts have other widths when it changes. */
	public float density() {
		return this.scale;
	}

	public float opacity() {
		return this.opacity;
	}
}
