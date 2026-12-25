package io.github.dpotentt.potentclient.ui.widget;

import io.github.dpotentt.potentclient.ui.draw.Canvas;
import java.util.function.BooleanSupplier;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/** Something of our own that is on or off. It always shows how things are, also if they change somewhere else. */
public class ToggleRow extends Row {
	private final BooleanSupplier state;
	private final Runnable toggle;
	private final Pill pill;

	public ToggleRow(Component name, BooleanSupplier state, Runnable toggle) {
		super(name);
		this.state = state;
		this.toggle = toggle;
		this.pill = new Pill(state.getAsBoolean());
	}

	protected final void toggle() {
		this.toggle.run();
	}

	@Override
	protected void press(InputWithModifiers input) {
		this.toggle();
	}

	@Override
	protected float drawValue(Canvas canvas, float right, float middle, float lit) {
		float left = right - Pill.WIDTH;
		this.pill.draw(canvas, left, middle, this.state.getAsBoolean(), lit, this.isActive() ? 1 : 0.4f);
		return left;
	}

	@Override
	protected void updateWidgetNarration(NarrationElementOutput output) {
		output.add(NarratedElementType.TITLE, CommonComponents.optionNameValue(this.getMessage(),
				this.state.getAsBoolean() ? CommonComponents.OPTION_ON : CommonComponents.OPTION_OFF));
		output.add(NarratedElementType.USAGE, Component.translatable("narration.button.usage.focused"));
	}
}
