package io.github.dpotentt.potentclient.ui.widget;

import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.ResettableOptionWidget;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/** A slider of the game for a number of ours. Like all of the game's buttons, it is shown by a {@link GameRow}. */
public final class NumberSlider extends AbstractSliderButton implements ResettableOptionWidget {
	private final Component name;
	private final Supplier<Float> now;
	private final float from;
	private final float to;
	private final float step;
	private final Function<Float, Component> shown;
	private final Consumer<Float> change;

	/**
	 * @param now   the number, which can also change in other ways
	 * @param shown what the player reads for a number
	 */
	public NumberSlider(Component name, Supplier<Float> now, float from, float to, float step, Function<Float, Component> shown,
			Consumer<Float> change) {
		super(0, 0, 150, 20, name, (now.get() - from) / (to - from));
		this.name = name;
		this.now = now;
		this.from = from;
		this.to = to;
		this.step = step;
		this.shown = shown;
		this.change = change;
		this.updateMessage();
	}

	private float number() {
		return Math.min(this.to, this.from + Math.round(this.value * (this.to - this.from) / this.step) * this.step);
	}

	@Override
	protected void updateMessage() {
		this.setMessage(CommonComponents.optionNameValue(this.name, this.shown.apply(this.number())));
	}

	@Override
	protected void applyValue() {
		float number = this.number();
		this.value = (number - this.from) / (this.to - this.from);
		this.change.accept(number);
	}

	@Override
	public void resetValue() {
		double current = (this.now.get() - this.from) / (this.to - this.from);
		if (current != this.value) {
			this.value = current;
			this.updateMessage();
		}
	}

	/** One step for every key. */
	@Override
	public boolean keyPressed(KeyEvent event) {
		if (!event.isLeft() && !event.isRight()) {
			return super.keyPressed(event);
		}
		this.setValue(this.value + (event.isLeft() ? -1 : 1) * this.step / (this.to - this.from));
		return true;
	}
}
