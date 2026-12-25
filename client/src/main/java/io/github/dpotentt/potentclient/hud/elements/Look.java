package io.github.dpotentt.potentclient.hud.elements;

import io.github.dpotentt.potentclient.feature.Option;
import io.github.dpotentt.potentclient.feature.Options;
import io.github.dpotentt.potentclient.hud.Backgrounds;
import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.GameText;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.draw.Type;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;

/** What the player can choose about how an element looks: its background, its colours and its letters. */
final class Look {
	enum Letters {
		MINECRAFT, SMOOTH, BOLD
	}

	/** How far one line is below the other. */
	static final float LINE = 11;
	private static final float CORNER = 4;

	final Option.Color text;
	final Option.Color label;
	private final Option.Switch background;
	private final Option.Color backgroundColor;
	private final Option.Choice<Backgrounds.Corners> corners;
	private final Option.Choice<Letters> letters;
	private final Option.Switch shadow;

	Look(Options options, boolean background) {
		this.text = options.color("text_color", Palette.WHITE);
		this.label = options.color("label_color", Palette.PURPLE_LIGHT);
		this.background = options.onOff("background", background);
		this.backgroundColor = options.color("background_color", 0x990B0910);
		this.corners = options.choice("corners", Backgrounds.Corners.SAME);
		this.letters = options.choice("letters", Letters.MINECRAFT);
		this.shadow = options.onOff("shadow", true);
	}

	private Type type() {
		return this.letters.get() == Letters.BOLD ? Type.STRONG : Type.BODY;
	}

	/** Changes when texts have another width than before. */
	int kind() {
		return this.letters.get().ordinal();
	}

	void drawBehind(Canvas canvas, float x, float y, float width, float height) {
		if (this.background.on()) {
			Backgrounds.draw(canvas, x, y, width, height, CORNER, this.corners.get(), this.backgroundColor.now());
		}
	}

	float width(Canvas canvas, Component text) {
		return this.letters.get() == Letters.MINECRAFT ? GameText.width(text) : canvas.width(this.type(), text);
	}

	void draw(Canvas canvas, Component text, float x, float middle, int color) {
		if (this.letters.get() == Letters.MINECRAFT) {
			GameText.draw(canvas, text, x, middle, color, this.shadow.on());
			return;
		}
		if (this.shadow.on()) {
			// Without the colours of its parts, which a shadow doesn't have.
			FormattedCharSequence plain = FormattedCharSequence.forward(text.getString(), Style.EMPTY);
			canvas.text(this.type(), plain, x + 0.7f, middle + 0.7f, Palette.fade(0xB0000000, (color >>> 24) / 255f));
		}
		canvas.text(this.type(), text, x, middle, color);
	}

	/** Smaller, if there isn't enough room for it. */
	void drawFitted(Canvas canvas, Component text, float center, float middle, float room, int color) {
		float width = this.width(canvas, text);
		float before = canvas.zoom(center, middle, width <= room ? 1 : (float) Math.max(1, Math.floor(room / width * canvas.scale())) / canvas.scale());
		this.drawCentered(canvas, text, 0, 0, color);
		canvas.zoomBack(before);
	}

	void drawCentered(Canvas canvas, Component text, float center, float middle, int color) {
		this.draw(canvas, text, center - this.width(canvas, text) / 2, middle, color);
	}

	void drawRight(Canvas canvas, Component text, float right, float middle, int color) {
		this.draw(canvas, text, right - this.width(canvas, text), middle, color);
	}
}
