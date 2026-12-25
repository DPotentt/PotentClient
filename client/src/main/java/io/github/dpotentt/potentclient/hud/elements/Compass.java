package io.github.dpotentt.potentclient.hud.elements;

import io.github.dpotentt.potentclient.feature.Option;
import io.github.dpotentt.potentclient.feature.Options;
import io.github.dpotentt.potentclient.hud.Anchor;
import io.github.dpotentt.potentclient.hud.HudFrame;
import io.github.dpotentt.potentclient.hud.HudSize;
import io.github.dpotentt.potentclient.hud.Spot;
import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/** A band with the directions, which turns with the player. */
final class Compass extends OwnElement {
	private static final String[] NAMES = {"S", "SW", "W", "NW", "N", "NE", "E", "SE"};
	private static final int BETWEEN = 15;
	private static final float HEIGHT = 20;

	private final Option.Range width = this.options.number("width", 170, 80, 320, 10, Options::whole);
	private final Option.Range view = this.options.number("shown_angle", 160, 60, 360, 10, value -> Component.literal(Math.round(value) + "°"));
	private final Option.Switch degrees = this.options.onOff("degrees", true);
	private final Look look = new Look(this.options, true);

	Compass() {
		super("compass", Icon.COMPASS, Spot.at(Anchor.TOP, 0, 4).shown(false));
	}

	@Override
	public HudSize size(HudFrame frame) {
		return new HudSize(this.width.get(), HEIGHT + (this.degrees.on() ? 10 : 0));
	}

	@Override
	public void draw(HudFrame frame) {
		Canvas canvas = frame.canvas();
		float width = this.width.get();
		float yaw = this.isPlaying() ? this.game.player.getViewYRot(frame.partialTick()) : 200;
		this.look.drawBehind(canvas, 0, 0, width, HEIGHT);
		float shown = this.view.get();
		int text = this.look.text.now();
		int accent = this.look.label.now();
		for (int angle = 0; angle < 360; angle += BETWEEN) {
			float away = Mth.wrapDegrees(angle - yaw);
			float part = Math.abs(away) / (shown / 2);
			if (part >= 1) {
				continue;
			}
			// They come and go at the ends.
			float strength = Math.min(1, (1 - part) * 4);
			float x = width / 2 + away / shown * width;
			if (angle % 45 == 0) {
				boolean main = angle % 90 == 0;
				this.look.drawCentered(canvas, Component.literal(NAMES[angle / 45]), x, HEIGHT / 2, Palette.fade(main ? text : accent, strength * (main ? 1 : 0.85f)));
			} else {
				canvas.fill(x - 0.5f, HEIGHT / 2 - 2.5f, 1, 5, Palette.fade(text, strength * 0.35f));
			}
		}
		canvas.box(width / 2 - 0.75f, HEIGHT - 4, 1.5f, 4, 0.75f, accent);
		if (this.degrees.on()) {
			this.look.drawCentered(canvas, Component.literal(Math.floorMod(Math.round(yaw) + 180, 360) + "°"), width / 2, HEIGHT + 6, text);
		}
	}
}
