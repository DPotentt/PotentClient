package io.github.dpotentt.potentclient.hud.elements;

import io.github.dpotentt.potentclient.feature.Option;
import io.github.dpotentt.potentclient.feature.Options;
import io.github.dpotentt.potentclient.hud.Anchor;
import io.github.dpotentt.potentclient.hud.Backgrounds;
import io.github.dpotentt.potentclient.hud.HudFrame;
import io.github.dpotentt.potentclient.hud.HudSize;
import io.github.dpotentt.potentclient.hud.Spot;
import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.GameText;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.draw.Motion;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import java.util.Locale;
import net.minecraft.client.KeyMapping;
import net.minecraft.network.chat.Component;

/** The keys for walking and the mouse buttons, which light up while they are pressed. */
final class Keystrokes extends OwnElement {
	private static final float KEY = 19;
	private static final float BAR = 11;

	private final Option.Switch mouse = this.options.onOff("mouse_buttons", true);
	private final Option.Switch rate = this.options.onOff("click_rate", true);
	private final Option.Switch space = this.options.onOff("space_bar", true);
	private final Option.Range gap = this.options.number("gap", 2, 0, 6, 1, Options::whole);
	private final Option.Switch background = this.options.onOff("background", true);
	private final Option.Choice<Backgrounds.Corners> corners = this.options.choice("corners", Backgrounds.Corners.SAME);
	private final Option.Color color = this.options.color("key_color", 0x990B0910);
	private final Option.Color pressed = this.options.color("pressed_color", 0xD9A855F7);
	private final Option.Color text = this.options.color("text_color", Palette.WHITE);
	private final Option.Color pressedText = this.options.color("pressed_text_color", Palette.WHITE);
	private final Motion[] motions = new Motion[7];

	Keystrokes() {
		super("keystrokes", Icon.KEYBOARD, Spot.at(Anchor.BOTTOM_LEFT, 4, -24).shown(false));
		for (int i = 0; i < this.motions.length; i++) {
			this.motions[i] = new Motion(0, 0.03f);
		}
	}

	private float width() {
		return 3 * KEY + 2 * this.gap.get();
	}

	@Override
	public HudSize size(HudFrame frame) {
		float height = 2 * KEY + this.gap.get();
		height += this.mouse.on() ? KEY + this.gap.get() : 0;
		height += this.space.on() ? BAR + this.gap.get() : 0;
		return new HudSize(this.width(), height);
	}

	@Override
	public void draw(HudFrame frame) {
		Canvas canvas = frame.canvas();
		var keys = this.game.options;
		float step = KEY + this.gap.get();
		this.key(canvas, 0, keys.keyUp, step, 0, KEY);
		this.key(canvas, 1, keys.keyLeft, 0, step, KEY);
		this.key(canvas, 2, keys.keyDown, step, step, KEY);
		this.key(canvas, 3, keys.keyRight, 2 * step, step, KEY);
		float top = 2 * step;
		if (this.mouse.on()) {
			float half = (this.width() - this.gap.get()) / 2;
			this.button(canvas, 4, keys.keyAttack, "LMB", Presses.ATTACK, 0, top, half);
			this.button(canvas, 5, keys.keyUse, "RMB", Presses.USE, half + this.gap.get(), top, half);
			top += step;
		}
		if (this.space.on()) {
			float lit = this.behind(canvas, 6, keys.keyJump, 0, top, this.width(), BAR);
			canvas.box(this.width() * 0.3f, top + BAR / 2 - 1, this.width() * 0.4f, 2, this.corners.get().radius(1), Palette.mix(this.text.now(), this.pressedText.now(), lit));
		}
	}

	private float behind(Canvas canvas, int index, KeyMapping key, float x, float y, float width, float height) {
		float lit = this.motions[index].to(canvas, key.isDown() && this.game.gui.screen() == null);
		// Without a background, a key only has one while it is pressed. Otherwise nobody would see that it is.
		int before = this.background.on() && Backgrounds.chosen() != Backgrounds.NONE ? this.color.now() : this.pressed.now() & 0xFFFFFF;
		canvas.box(x, y, width, height, this.corners.get().radius(4), Palette.mix(before, this.pressed.now(), lit));
		return lit;
	}

	private void key(Canvas canvas, int index, KeyMapping key, float x, float y, float width) {
		float lit = this.behind(canvas, index, key, x, y, width, KEY);
		Component name = Component.literal(key.getTranslatedKeyMessage().getString().toUpperCase(Locale.ROOT));
		GameText.fitted(canvas, name, x + width / 2, y + KEY / 2, width - 3, Palette.mix(this.text.now(), this.pressedText.now(), lit), true);
	}

	private void button(Canvas canvas, int index, KeyMapping key, String name, Presses presses, float x, float y, float width) {
		float lit = this.behind(canvas, index, key, x, y, width, KEY);
		int color = Palette.mix(this.text.now(), this.pressedText.now(), lit);
		int rate = this.rate.on() ? presses.perSecond() : 0;
		GameText.fitted(canvas, Component.literal(name), x + width / 2, y + KEY / 2 - (rate > 0 ? 3 : 0), width - 3, color, true);
		if (rate > 0) {
			GameText.fitted(canvas, Component.literal(rate + " CPS"), x + width / 2, y + KEY / 2 + 5, width * 0.75f, Palette.fade(color, 0.8f), true);
		}
	}
}
