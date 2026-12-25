package io.github.dpotentt.potentclient.features;

import io.github.dpotentt.potentclient.feature.Features;
import io.github.dpotentt.potentclient.hud.Slots;
import io.github.dpotentt.potentclient.ui.Texts;
import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.GameText;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.world.item.ItemStack;

/** What is in a box, slot by slot, in the box next to the mouse. */
final class ContentsTooltip implements ClientTooltipComponent {
	/** For the line that says how full the box is. */
	private static final int LINE = 11;
	private static final int SLOTS = 27;

	private final BoxPreview.Contents contents;
	private final BoxPreview options = Features.BOX_PREVIEW;
	private final BoxPreview.Shape shape = this.options.shape.get();
	/** From one slot to the next, and from the corner to the first thing. */
	private final int cell = this.shape == BoxPreview.Shape.HOTBAR ? Slots.STEP : 18;
	private final int edge = this.shape == BoxPreview.Shape.CHEST ? Slots.CHEST_EDGE : 3;
	private final int columns;
	private final int rows;
	private final int width;
	private final int height;

	ContentsTooltip(BoxPreview.Contents contents) {
		this.contents = contents;
		List<ItemStack> items = contents.items();
		this.columns = Math.max(1, Math.min(this.options.columns.whole(), items.size()));
		this.rows = (items.size() + this.columns - 1) / this.columns;
		int text = this.options.used.on() ? (int) Math.ceil(GameText.width(Texts.of("tooltip.box_used", contents.used(), SLOTS))) + 4 : 0;
		int slots = this.shape == BoxPreview.Shape.HOTBAR ? 2 : 2 * this.edge - (this.shape == BoxPreview.Shape.CHEST ? 2 : 1);
		this.width = Math.max(this.columns * this.cell + slots, text > 0 ? text + 2 * this.edge : 0);
		this.height = this.rows * this.cell + slots + (text > 0 ? LINE : 0);
	}

	@Override
	public int getHeight(Font font) {
		return (int) Math.ceil(this.height * this.options.size.get()) + 4;
	}

	@Override
	public int getWidth(Font font) {
		return (int) Math.ceil(this.width * this.options.size.get());
	}

	@Override
	public void extractImage(Font font, int x, int y, int width, int height, GuiGraphicsExtractor graphics) {
		Canvas canvas = Canvas.of(graphics);
		float before = canvas.zoom(x, y, this.options.size.get());
		boolean round = this.shape == BoxPreview.Shape.ROUNDED;
		boolean pictures = this.shape == BoxPreview.Shape.HOTBAR || this.shape == BoxPreview.Shape.CHEST;
		switch (this.shape) {
			case HOTBAR -> Slots.draw(canvas, 0, 0, this.columns, this.rows, this.contents.tint());
			case CHEST -> Slots.drawChest(canvas, this.columns, this.rows, this.width, this.height, this.contents.tint());
			case ROUNDED, SQUARE -> canvas.card(0, 0, this.width, this.height, round ? 5 : 0, this.contents.fill(), this.contents.line());
			case NONE -> {
			}
		}
		int index = 0;
		for (ItemStack item : this.contents.items()) {
			int left = this.edge + index % this.columns * this.cell;
			int top = this.edge + index / this.columns * this.cell;
			if (!pictures) {
				canvas.box(left, top, this.cell - 1, this.cell - 1, round ? 3 : 0, this.options.cells.now());
			}
			if (!item.isEmpty()) {
				graphics.item(item, left, top);
				// Without a number, there still is the bar of a tool.
				graphics.itemDecorations(font, item, left, top, this.options.counts.on() ? null : "");
			}
			index++;
		}
		if (this.options.used.on()) {
			// The window of a chest has dark letters on a light ground.
			boolean chest = this.shape == BoxPreview.Shape.CHEST;
			float middle = this.height - LINE / 2f + (this.shape == BoxPreview.Shape.HOTBAR ? 1 : 1 - this.edge);
			GameText.draw(canvas, Texts.of("tooltip.box_used", this.contents.used(), SLOTS), this.shape == BoxPreview.Shape.HOTBAR ? 1 : this.edge + 1, middle,
					chest ? 0xFF404040 : Palette.TEXT, !chest);
		}
		canvas.zoomBack(before);
	}
}
