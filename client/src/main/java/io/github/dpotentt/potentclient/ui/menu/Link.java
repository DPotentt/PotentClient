package io.github.dpotentt.potentclient.ui.menu;

import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.draw.Type;
import io.github.dpotentt.potentclient.ui.widget.Control;
import java.util.function.Consumer;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.network.chat.Component;

/** A line of small text that can be pressed. */
final class Link extends Control {
	private final int color;
	private final boolean atRight;
	private final Consumer<InputWithModifiers> action;

	/** @param atRight whether it ends at the right edge of its place, or begins at the left one */
	Link(Component text, int color, boolean atRight, Consumer<InputWithModifiers> action) {
		super(0, 0, 0, 0, text);
		this.color = color;
		this.atRight = atRight;
		this.action = action;
	}

	int wantedWidth() {
		return (int) Math.ceil(Canvas.measure(Type.SMALL, this.getMessage()));
	}

	@Override
	protected void press(InputWithModifiers input) {
		this.action.accept(input);
	}

	@Override
	protected void draw(Canvas canvas, float lit) {
		float middle = this.getY() + this.getHeight() / 2f;
		float width = Math.min(this.getWidth(), canvas.width(Type.SMALL, this.getMessage()));
		float x = this.atRight ? this.getRight() - width : this.getX();
		canvas.text(Type.SMALL, canvas.fit(Type.SMALL, this.getMessage(), this.getWidth()), x, middle,
				Palette.mix(this.color, Palette.WHITE, lit));
		if (lit > 0) {
			canvas.fill(x, middle + 5, width, canvas.hairline(), Palette.fade(Palette.PURPLE_LIGHT, lit));
		}
	}
}
