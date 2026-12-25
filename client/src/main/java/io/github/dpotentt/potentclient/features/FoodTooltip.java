package io.github.dpotentt.potentclient.features;

import io.github.dpotentt.potentclient.feature.Features;
import io.github.dpotentt.potentclient.ui.Texts;
import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.GameText;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.draw.Stencil;
import java.util.Locale;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.network.chat.Component;

/** Two lines in the box next to the mouse: what a food gives for the hunger, and for the saturation. */
final class FoodTooltip implements ClientTooltipComponent {
	private static final int STEP = 9;
	private static final int LINE = 11;

	private final Food.Values values;

	FoodTooltip(Food.Values values) {
		this.values = values;
	}

	private Component number(boolean saturation) {
		String number = saturation ? String.format(Locale.ROOT, "%.1f", this.values.saturation()) : Integer.toString(this.values.nutrition());
		return Component.literal("+" + number + " ").append(Texts.of(saturation ? "food.saturation" : "food.hunger"));
	}

	private static int icons(float value) {
		return Math.max(1, (int) Math.ceil(value / 2));
	}

	@Override
	public int getHeight(Font font) {
		return 2 * LINE + 2;
	}

	@Override
	public int getWidth(Font font) {
		if (this.values.numbers()) {
			return STEP + 4 + Math.max(font.width(this.number(false)), font.width(this.number(true)));
		}
		return STEP * Math.max(icons(this.values.nutrition()), icons(this.values.saturation()));
	}

	@Override
	public void extractImage(Font font, int x, int y, int width, int height, GuiGraphicsExtractor graphics) {
		Canvas canvas = Canvas.of(graphics);
		int color = Features.FOOD.color.now();
		int below = y + LINE;
		Stencil stencil = Stencil.of(Food.EMPTY);
		if (this.values.numbers()) {
			graphics.blitSprite(GuiPipeline.TEXTURED, Food.FULL, x, y, STEP, STEP);
			canvas.stencil(stencil, x, below, STEP, 0, 1, color);
			GameText.draw(canvas, this.number(false), x + STEP + 4, y + 4.5f, Palette.WHITE, true);
			GameText.draw(canvas, this.number(true), x + STEP + 4, below + 4.5f, color, true);
			return;
		}
		for (int i = 0; i < icons(this.values.nutrition()); i++) {
			graphics.blitSprite(GuiPipeline.TEXTURED, Food.EMPTY, x + i * STEP, y, STEP, STEP);
			graphics.blitSprite(GuiPipeline.TEXTURED, i * 2 + 1 == this.values.nutrition() ? Food.HALF : Food.FULL, x + i * STEP, y, STEP, STEP);
		}
		for (int i = 0; i < icons(this.values.saturation()); i++) {
			float part = Math.min(1, this.values.saturation() / 2 - i);
			canvas.stencil(stencil, x + i * STEP, below, STEP, 0, 1, Palette.fade(color, 0.25f));
			canvas.stencil(stencil, x + i * STEP, below, STEP, 1 - part, 1, color);
		}
	}
}
