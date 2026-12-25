package io.github.dpotentt.potentclient.features;

import io.github.dpotentt.potentclient.feature.Feature;
import io.github.dpotentt.potentclient.feature.Option;
import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** The picture with Mojang's logo while the game loads, in other colours and with a bar of our own. */
public final class LoadingScreen extends Feature {
	private static final float BAR = 5;

	private final Option.Color background = this.options.color("background_color", 0xFF4C1D95);
	private final Option.Color bar = this.options.color("bar_color", Palette.WHITE);
	private final Option.Switch signed = this.options.onOff("own_logo", true);

	public LoadingScreen() {
		super("loading_screen", Group.SCREEN, Icon.MONITOR, true);
	}

	public int background() {
		return this.background.now() | 0xFF000000;
	}

	/** @param progress and shown from 0 to 1 */
	public void drawBar(GuiGraphicsExtractor graphics, int left, int top, int right, int bottom, float progress, float shown) {
		Canvas canvas = Canvas.of(graphics);
		float middle = (top + bottom) / 2f;
		int color = Palette.fade(this.bar.now(), shown);
		float width = right - left;
		canvas.box(left, middle - BAR / 2, width, BAR, BAR / 2, Palette.fade(color, 0.22f));
		if (progress > 0) {
			canvas.box(left, middle - BAR / 2, Math.max(BAR, width * progress), BAR, BAR / 2, color);
		}
		if (this.signed.on()) {
			float before = canvas.fade(shown);
			canvas.logo(graphics.guiWidth() / 2f, Math.min(bottom + 20, graphics.guiHeight() - 12), 18);
			canvas.opacity(before);
		}
	}
}
