package io.github.dpotentt.potentclient.ui.hub;

import io.github.dpotentt.potentclient.PotentClient;
import io.github.dpotentt.potentclient.ui.Texts;
import io.github.dpotentt.potentclient.ui.widget.GameRow;
import io.github.dpotentt.potentclient.ui.widget.Row;
import java.util.function.Consumer;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Tooltip;

/** A switch for one of Potent Client's own settings. */
final class OwnSwitch {
	private OwnSwitch() {
	}

	/** @param key of its name; the explanation has the same key with ".hint" */
	static Row of(String key, boolean on, Consumer<Boolean> change) {
		return GameRow.of(CycleButton.onOffBuilder(on)
				.withTooltip(value -> Tooltip.create(Texts.of(key + ".hint")))
				.create(Texts.of(key), (button, value) -> {
					change.accept(value);
					PotentClient.settingsChanged();
				}), null);
	}
}
