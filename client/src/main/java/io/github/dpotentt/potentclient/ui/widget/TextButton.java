package io.github.dpotentt.potentclient.ui.widget;

import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Paint;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.draw.Type;
import java.util.function.Consumer;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.network.chat.Component;

/** A button with a word on it. */
public final class TextButton extends Control {
	public static final int HEIGHT = 18;

	private boolean main;
	private final Consumer<InputWithModifiers> action;

	/** @param main whether it is the one that most players want */
	public TextButton(Component name, boolean main, Consumer<InputWithModifiers> action) {
		super(0, 0, 0, HEIGHT, name);
		this.main = main;
		this.action = action;
	}

	/** @param main whether it stands out from now on */
	public void main(boolean main) {
		this.main = main;
	}

	/** How wide it has to be for its word, which is a lot longer in some languages than in others. */
	public static int widthOf(Component name) {
		return Math.round(Canvas.measure(Type.STRONG, name)) + 20;
	}

	@Override
	protected void press(InputWithModifiers input) {
		this.action.accept(input);
	}

	@Override
	protected void draw(Canvas canvas, float lit) {
		float x = this.getX();
		float y = this.getY();
		float width = this.getWidth();
		float height = this.getHeight();
		float strength = this.isActive() ? 1 : 0.4f;
		if (this.main) {
			canvas.box(x, y, width, height, 5, Paint.BRAND.fade(strength));
			canvas.box(x, y, width, height, 5, Palette.fade(Palette.WHITE, 0.12f * lit));
		} else {
			canvas.card(x, y, width, height, 5, Palette.fade(Palette.mix(0xB3221E2C, 0xE6302B3D, lit), strength),
					Palette.mix(Palette.LINE, Palette.LINE_LIT, lit));
		}
		canvas.textCentered(Type.STRONG, canvas.fit(Type.STRONG, this.getMessage(), width - 8), x + width / 2, y + height / 2,
				this.isActive() ? Palette.WHITE : Palette.FAINT);
	}
}
