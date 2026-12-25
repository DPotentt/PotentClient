package io.github.dpotentt.potentclient.features;

import io.github.dpotentt.potentclient.feature.Feature;
import io.github.dpotentt.potentclient.feature.Option;
import io.github.dpotentt.potentclient.feature.Options;
import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.draw.Paint;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/** The edges of the screen turn red when there are only a few hearts left. */
public final class LowHealth extends Feature {
	private final Option.Range hearts = this.options.number("hearts", 3, 0.5f, 8, 0.5f, value -> Component.literal(Options.tenths(value).getString() + " ♥"));
	private final Option.Color color = this.options.color("color", 0xB3EF4444);
	private final Option.Range width = this.options.number("width", 40, 10, 120, 5, Options::whole);
	private final Option.Switch pulse = this.options.onOff("pulse", true);

	public LowHealth() {
		super("low_health", Group.SCREEN, Icon.HEART, false);
	}

	public void draw(GuiGraphicsExtractor graphics) {
		Minecraft game = Minecraft.getInstance();
		float health = game.player.getHealth();
		if (health <= 0 || health > this.hearts.get() * 2 || game.gameMode == null || !game.gameMode.canHurtPlayer()) {
			return;
		}
		Canvas canvas = Canvas.of(graphics);
		int color = Palette.fade(this.color.now(), this.pulse.on() ? 0.45f + 0.55f * Waves.at(900) : 1);
		int none = color & 0xFFFFFF;
		float wide = this.width.get();
		float right = graphics.guiWidth();
		float bottom = graphics.guiHeight();
		canvas.fill(0, 0, right, wide, Paint.topToBottom(color, none));
		canvas.fill(0, bottom - wide, right, wide, Paint.topToBottom(none, color));
		canvas.fill(0, 0, wide, bottom, Paint.leftToRight(color, none));
		canvas.fill(right - wide, 0, wide, bottom, Paint.leftToRight(none, color));
	}
}
