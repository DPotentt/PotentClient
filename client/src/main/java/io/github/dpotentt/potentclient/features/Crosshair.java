package io.github.dpotentt.potentclient.features;

import io.github.dpotentt.potentclient.feature.Feature;
import io.github.dpotentt.potentclient.feature.Option;
import io.github.dpotentt.potentclient.feature.Options;
import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** A crosshair that the player designs. */
public final class Crosshair extends Feature {
	public enum Shape {
		CROSS, T, CIRCLE, SQUARE, ARROW, NONE
	}

	private final Option.Choice<Shape> shape = this.options.choice("shape", Shape.CROSS);
	private final Option.Color color = this.options.color("color", Palette.WHITE);
	private final Option.Range length = this.options.number("length", 4, 1, 16, 0.5f, Options::tenths);
	private final Option.Range thickness = this.options.number("thickness", 1, 0.5f, 5, 0.25f, Options::tenths);
	private final Option.Range gap = this.options.number("crosshair_gap", 2, 0, 12, 0.5f, Options::tenths);
	private final Option.Switch dot = this.options.onOff("dot", true);
	private final Option.Range dotSize = this.options.number("dot_size", 1, 0.5f, 6, 0.25f, Options::tenths);
	private final Option.Switch outline = this.options.onOff("outline", true);
	private final Option.Color outlineColor = this.options.color("outline_color", 0x99000000);
	private final Option.Switch reacts = this.options.onOff("target_reacts", true);
	private final Option.Color target = this.options.color("target_color", 0xFFF87171);
	private final Option.Switch third = this.options.onOff("third_person", false);

	public Crosshair() {
		super("crosshair", Group.SCREEN, Icon.CROSSHAIR, false);
	}

	/** Whether it is also there when the player sees themselves. */
	public boolean isInThirdPerson() {
		return this.third.on();
	}

	public void draw(GuiGraphicsExtractor graphics) {
		Canvas canvas = Canvas.of(graphics);
		float x = canvas.snap(graphics.guiWidth() / 2f);
		float y = canvas.snap(graphics.guiHeight() / 2f);
		boolean aimed = this.reacts.on() && Minecraft.getInstance().crosshairPickEntity != null;
		int color = aimed ? this.target.now() : this.color.now();
		if (this.outline.on()) {
			this.draw(canvas, x, y, 0.5f, this.outlineColor.now());
		}
		this.draw(canvas, x, y, 0, color);
	}

	/** @param more how much larger everything is on every side */
	private void draw(Canvas canvas, float x, float y, float more, int color) {
		float length = this.length.get();
		float thick = this.thickness.get();
		float gap = this.gap.get();
		float wide = thick + 2 * more;
		switch (this.shape.get()) {
			case CROSS, T -> {
				canvas.fill(x - gap - length - more, y - wide / 2, length + 2 * more, wide, color);
				canvas.fill(x + gap - more, y - wide / 2, length + 2 * more, wide, color);
				canvas.fill(x - wide / 2, y + gap - more, wide, length + 2 * more, color);
				if (this.shape.get() == Shape.CROSS) {
					canvas.fill(x - wide / 2, y - gap - length - more, wide, length + 2 * more, color);
				}
			}
			case CIRCLE -> canvas.ring(x, y, gap + length + more, wide, color);
			case SQUARE -> {
				float half = gap + length + more;
				canvas.fill(x - half, y - half, 2 * half, wide, color);
				canvas.fill(x - half, y + half - wide, 2 * half, wide, color);
				canvas.fill(x - half, y - half + wide, wide, 2 * half - 2 * wide, color);
				canvas.fill(x + half - wide, y - half + wide, wide, 2 * half - 2 * wide, color);
			}
			case ARROW -> {
				// Steps of one real pixel, which look like a slanted line.
				float step = 1 / canvas.density();
				for (float down = 0; down < length + gap; down += step) {
					canvas.fill(x - down - wide / 2, y + down - more, wide, step + 2 * more, color);
					canvas.fill(x + down - wide / 2, y + down - more, wide, step + 2 * more, color);
				}
			}
			case NONE -> {
			}
		}
		if (this.dot.on()) {
			float size = this.dotSize.get() + 2 * more;
			canvas.box(x - size / 2, y - size / 2, size, size, size > 2 ? size / 2 : 0, color);
		}
	}
}
