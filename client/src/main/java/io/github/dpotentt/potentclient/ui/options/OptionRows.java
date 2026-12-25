package io.github.dpotentt.potentclient.ui.options;

import io.github.dpotentt.potentclient.feature.Option;
import io.github.dpotentt.potentclient.ui.widget.ColorRow;
import io.github.dpotentt.potentclient.ui.widget.GameRow;
import io.github.dpotentt.potentclient.ui.widget.NumberSlider;
import io.github.dpotentt.potentclient.ui.widget.Row;
import io.github.dpotentt.potentclient.ui.widget.ToggleRow;
import net.minecraft.client.gui.components.CycleButton;

/** A line for each kind of option. */
public final class OptionRows {
	/** What else has to be done when an option changes. */
	public interface Change {
		/** @param step whether it is a step of its own, and not one of many small ones */
		void before(boolean step);

		void after();
	}

	private OptionRows() {
	}

	public static Row of(Option<?> option, Change change) {
		Row row = switch (option) {
			case Option.Switch onOff -> new ToggleRow(onOff.name(), onOff::own, () -> {
				change.before(true);
				onOff.set(!onOff.own());
				change.after();
			});
			case Option.Range range -> GameRow.of(new NumberSlider(range.name(), range::own, range.from(), range.to(), range.step(),
					range::shown, number -> {
						change.before(false);
						range.set(number);
						change.after();
					}), null);
			case Option.Choice<?> choice -> choiceRow(choice, change);
			case Option.Color color -> new ColorRow(color.name(), color::own, tint -> {
				change.before(false);
				color.set(tint);
				change.after();
			});
		};
		row.usableIf(option::isNeeded);
		if (option.explanation() != null) {
			row.hint(option.explanation());
		}
		return row;
	}

	private static <E extends Enum<E>> Row choiceRow(Option.Choice<E> choice, Change change) {
		return GameRow.of(CycleButton.builder(choice::shown, choice.own()).withValues(choice.values())
				.create(choice.name(), (button, value) -> {
					change.before(false);
					choice.set(value);
					change.after();
				}), null);
	}
}
