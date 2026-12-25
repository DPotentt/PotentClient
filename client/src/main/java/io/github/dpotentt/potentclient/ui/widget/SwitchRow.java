package io.github.dpotentt.potentclient.ui.widget;

import io.github.dpotentt.potentclient.ui.draw.Canvas;
import net.minecraft.client.gui.components.AbstractCycleButton;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.network.chat.CommonComponents;

/** Something that is on or off. */
final class SwitchRow extends GameRow<AbstractCycleButton<?>> {
	private final Pill pill;

	SwitchRow(AbstractCycleButton<?> button, boolean follows) {
		super(button.name, button, follows);
		this.pill = new Pill(this.isOn());
	}

	/** If the two values are called anything else than "on" and "off", the names have to be visible. */
	static boolean fits(AbstractCycleButton<?> button) {
		return button.getValue() instanceof Boolean value
				&& ChoiceRow.value(button).equals(value ? CommonComponents.OPTION_ON : CommonComponents.OPTION_OFF);
	}

	private boolean isOn() {
		return this.widget.getValue() == Boolean.TRUE;
	}

	@Override
	protected void press(InputWithModifiers input) {
		this.widget.onPress(input);
	}

	@Override
	protected float drawValue(Canvas canvas, float right, float middle, float lit) {
		float left = right - Pill.WIDTH;
		this.pill.draw(canvas, left, middle, this.isOn(), lit, this.isActive() ? 1 : 0.4f);
		return left;
	}
}
