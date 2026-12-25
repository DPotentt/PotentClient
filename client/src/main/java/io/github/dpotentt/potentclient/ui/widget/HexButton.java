package io.github.dpotentt.potentclient.ui.widget;

import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.draw.Paint;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.draw.Type;
import java.util.function.Consumer;
import java.util.function.IntSupplier;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.network.chat.Component;

/** An icon in a hexagon. Its name appears when the mouse rests on it. */
public class HexButton extends Control {
	public static final int SIZE = 22;
	private static final int COUNT = 10;

	private final Icon icon;
	private final Consumer<InputWithModifiers> action;
	private boolean marked;
	private IntSupplier count = () -> 0;

	public HexButton(int x, int y, Icon icon, Component name, Consumer<InputWithModifiers> action) {
		super(x, y, SIZE, SIZE, name);
		this.icon = icon;
		this.action = action;
	}

	/** @param on whether what it stands for is switched on */
	public void mark(boolean on) {
		this.marked = on;
	}

	/** @param count of something new, shown at its corner unless it is 0 */
	public HexButton count(IntSupplier count) {
		this.count = count;
		return this;
	}

	/** Draws a number on a small purple background. @return where that begins */
	public static float drawCount(Canvas canvas, int count, float right, float middle) {
		Component text = Component.literal(count > 99 ? "99+" : Integer.toString(count));
		float width = Math.max(COUNT, canvas.width(Type.SMALL, text) + 6);
		canvas.box(right - width, middle - COUNT / 2f, width, COUNT, COUNT / 2f, Palette.FILL);
		canvas.textCentered(Type.SMALL, text, right - width / 2, middle, Palette.WHITE);
		return right - width;
	}

	/** There is no room for the name, so it is what the hint says. */
	@Override
	public Component hint() {
		Component hint = super.hint();
		return hint == null ? this.getMessage() : hint;
	}

	@Override
	protected void press(InputWithModifiers input) {
		this.action.accept(input);
	}

	@Override
	protected void draw(Canvas canvas, float lit) {
		float x = this.getX() + this.getWidth() / 2f;
		float y = this.getY() + this.getHeight() / 2f;
		canvas.hexagon(x, y, SIZE + 2, Paint.of(Palette.mix(0x9918151F, 0xE6221E2C, lit)),
				Paint.of(Palette.mix(this.marked ? Palette.PURPLE : Palette.LINE_LIT, Palette.PURPLE_LIGHT, lit)));
		int color = !this.isActive() ? Palette.FAINT
				: Palette.mix(this.marked ? Palette.PURPLE_LIGHT : Palette.TEXT, Palette.WHITE, lit);
		canvas.icon(this.icon, x, y, 11, color);
		int count = this.count.getAsInt();
		if (count > 0) {
			drawCount(canvas, count, this.getRight() + 3, this.getY() + 4);
		}
	}
}
