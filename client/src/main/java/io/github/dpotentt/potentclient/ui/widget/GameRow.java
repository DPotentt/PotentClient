package io.github.dpotentt.potentclient.ui.widget;

import net.minecraft.client.OptionInstance;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractCycleButton;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.ResettableOptionWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
//? if >=26.4
import net.minecraft.network.chat.CommonComponents;
//? end
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/**
 * Shows a button or a slider of the game in our own way. The game's own one is never on the screen, but it does
 * the work: it knows the values, what they are called, when they can be changed and what happens then.
 *
 * @param <W> the kind of button
 */
public abstract class GameRow<W extends AbstractWidget> extends Row {
	protected final W widget;
	/** Whether the button belongs to one of the game's options, which can also change in other ways. */
	private final boolean follows;

	protected GameRow(Component name, W widget, boolean follows) {
		super(name);
		this.widget = widget;
		this.follows = follows;
		this.active = widget.active;
	}

	/** @param option what the button changes, if that is one of the game's options */
	public static Row of(AbstractWidget widget, @Nullable OptionInstance<?> option) {
		boolean follows = option != null;
		return switch (widget) {
			case NumberSlider slider -> new SliderRow(slider, null, true);
			case AbstractCycleButton<?> button when SwitchRow.fits(button) ->
					new SwitchRow(button, follows);
			case AbstractCycleButton<?> button -> new ChoiceRow(button, follows);
			case AbstractSliderButton slider -> new SliderRow(slider, option, follows);
			case AbstractButton button -> new ButtonRow(button);
			default -> new OtherRow(widget);
		};
	}

	/** What the game explains about its button at the moment. */
	static @Nullable Component tooltip(AbstractWidget widget) {
		return text(widget.tooltip.get());
	}

	public static @Nullable Component text(@Nullable Tooltip tooltip) {
		//? if >=26.4
		return tooltip == null || tooltip.messages.isEmpty() ? null : CommonComponents.joinLines(tooltip.messages);
		//? else
		//- return tooltip == null ? null : tooltip.message;
		//? end
	}

	@Override
	protected @Nullable Component explanation() {
		Component own = tooltip(this.widget);
		return own == null ? super.explanation() : own;
	}

	/** Whether the player is changing it right now. */
	protected boolean isBusy() {
		return false;
	}

	@Override
	public void tick() {
		this.active = this.widget.active;
		if (this.follows && !this.isBusy() && this.widget instanceof ResettableOptionWidget option) {
			option.resetValue();
		}
	}

	@Override
	protected void updateWidgetNarration(NarrationElementOutput output) {
		this.widget.updateNarration(output);
	}

	/** Already part of what the game's own button says. */
	@Override
	protected void updateTooltipNarration(NarrationElementOutput output) {
	}
}
