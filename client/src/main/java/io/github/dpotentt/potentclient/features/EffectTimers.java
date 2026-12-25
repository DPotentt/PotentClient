package io.github.dpotentt.potentclient.features;

import com.google.common.collect.Ordering;
import io.github.dpotentt.potentclient.feature.Feature;
import io.github.dpotentt.potentclient.feature.Option;
import io.github.dpotentt.potentclient.feature.Options;
import io.github.dpotentt.potentclient.hud.elements.Effects;
import io.github.dpotentt.potentclient.hud.Backgrounds;
import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.GameText;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.world.effect.MobEffectInstance;

/** Writes on the game's own icons for effects how long they last and how strong they are. */
public final class EffectTimers extends Feature {
	private static final int BOX = 24;
	private static final int STEP = 25;

	private final Option.Switch time = this.options.onOff("time_left", true);
	private final Option.Switch level = this.options.onOff("effect_level", true);
	private final Option.Switch ambient = this.options.onOff("beacon_effects", true);
	private final Option.Range size = this.options.number("text_size", 1, 0.7f, 1.4f, 0.05f, Options::percent);
	private final Option.Color color = this.options.color("text_color", Palette.WHITE);
	private final Option.Color levelColor = this.options.color("level_color", 0xFFD8B4FE);
	private final Option.Color behind = this.options.color("background_color", 0xB3000000);
	private final Option.Range warning = this.options.number("warning_time", 10, 0, 60, 1, Options::seconds);
	private final Option.Color warningColor = this.options.color("warning_color", 0xFFF87171);
	private final Option.Switch blink = this.options.onOff("warning_blink", true);

	public EffectTimers() {
		super("effect_timers", Group.SCREEN, Icon.BOTTLE, true);
	}

	/** Goes through the effects in the same order as the game, to find the same places. */
	public void draw(GuiGraphicsExtractor graphics) {
		Minecraft game = Minecraft.getInstance();
		var effects = game.player.getActiveEffects();
		if (effects.isEmpty() || game.gui.screen() != null && game.gui.screen().showsActiveEffects()) {
			return;
		}
		Canvas canvas = Canvas.of(graphics);
		int good = 0;
		int bad = 0;
		for (MobEffectInstance effect : Ordering.natural().reverse().sortedCopy(effects)) {
			if (!effect.showIcon()) {
				continue;
			}
			boolean helps = effect.getEffect().value().isBeneficial();
			int place = helps ? ++good : ++bad;
			if (!effect.isAmbient() || this.ambient.on()) {
				int y = 1 + (game.isDemo() ? 15 : 0) + (helps ? 0 : 26);
				this.draw(canvas, effect, graphics.guiWidth() - STEP * place, y);
			}
		}
	}

	private void draw(Canvas canvas, MobEffectInstance effect, int x, int y) {
		boolean ends = !effect.isInfiniteDuration() && effect.getDuration() <= this.warning.get() * 20;
		if (this.time.on()) {
			int color = ends ? this.warningColor.now() : this.color.now();
			color = ends && this.blink.on() ? Palette.fade(color, 0.45f + 0.55f * Waves.at(700)) : color;
			this.write(canvas, Component.literal(Effects.time(effect)), x + BOX / 2f, y + BOX - 5, false, color);
		}
		if (this.level.on() && effect.getAmplifier() > 0) {
			this.write(canvas, Effects.level(effect.getAmplifier()), x + BOX - 1, y + 6, true, this.levelColor.now());
		}
	}

	private void write(Canvas canvas, Component text, float x, float middle, boolean right, int color) {
		float width = GameText.width(text) + 3;
		float before = canvas.zoom(x, middle, this.size.get() * GameText.fit(canvas, text, BOX - 3));
		float left = right ? -width : -width / 2;
		Backgrounds.draw(canvas, left, -5, width, 10, 2, Backgrounds.Corners.SAME, this.behind.now());
		GameText.draw(canvas, text, left + 1.5f, 0, color, true);
		canvas.zoomBack(before);
	}
}
