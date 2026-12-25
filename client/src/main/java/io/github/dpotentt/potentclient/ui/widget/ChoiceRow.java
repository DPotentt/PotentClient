package io.github.dpotentt.potentclient.ui.widget;

import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.draw.Type;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractCycleButton;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.network.chat.Component;

/** One of several values. The arrows, or the left and the right key, go to the one before and after. */
final class ChoiceRow extends GameRow<AbstractCycleButton<?>> {
	private static final float THICK = 14;

	ChoiceRow(AbstractCycleButton<?> button, boolean follows) {
		super(button.name, button, follows);
	}

	static <V> Component value(AbstractCycleButton<V> button) {
		return button.valueStringifier.apply(button.getValue());
	}

	/** How wide the right side of a line is, so that all of them line up. */
	static float room(Row row) {
		return Math.clamp(row.getWidth() * 0.36f, 88, 150);
	}

	@Override
	protected void press(InputWithModifiers input) {
		this.widget.cycleValue(input.hasShiftDown() ? -1 : 1);
	}

	@Override
	protected boolean isValidClickButton(MouseButtonInfo button) {
		return button.isLeftMouse() || button.isRightMouse();
	}

	@Override
	public void onClick(MouseButtonEvent event, boolean doubleClick) {
		float left = this.getRight() - PADDING - room(this);
		boolean overBack = event.x() >= left && event.x() < left + THICK + 2;
		boolean back = overBack || event.buttonInfo().isRightMouse() || event.hasShiftDown();
		this.widget.cycleValue(back ? -1 : 1);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (this.isActive() && (event.isLeft() || event.isRight())) {
			this.playDownSound(Minecraft.getInstance().getSoundManager());
			this.widget.cycleValue(event.isLeft() ? -1 : 1);
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	protected float drawValue(Canvas canvas, float right, float middle, float lit) {
		float width = room(this);
		float left = right - width;
		canvas.card(left, middle - THICK / 2, width, THICK, 4, Palette.mix(0x66221E2C, 0xCC2C2738, lit),
				Palette.mix(Palette.LINE, Palette.LINE_LIT, lit));
		boolean active = this.isActive();
		double mouse = canvas.graphics().mouseX();
		boolean overBack = lit > 0 && mouse >= left && mouse < left + THICK + 2;
		int quiet = active ? Palette.MUTED : Palette.FAINT;
		canvas.icon(Icon.LEFT, left + THICK / 2, middle, 9, Palette.mix(quiet, overBack ? Palette.PURPLE_LIGHT : quiet, lit));
		canvas.icon(Icon.RIGHT, right - THICK / 2, middle, 9, Palette.mix(quiet, overBack ? quiet : Palette.PURPLE_LIGHT, lit));
		Component text = value(this.widget);
		float textRoom = width - 2 * THICK;
		float textWidth = Math.min(textRoom, canvas.width(Type.BODY, text));
		canvas.text(Type.BODY, canvas.fit(Type.BODY, text, textRoom), left + (width - textWidth) / 2, middle,
				active ? Palette.TEXT : Palette.FAINT);
		return left;
	}
}
