package io.github.dpotentt.potentclient.ui.widget;

import io.github.dpotentt.potentclient.ui.Texts;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/** Presses a button of the game that opens something else. */
public final class ButtonRow extends ActionRow {
	private final AbstractButton button;

	ButtonRow(AbstractButton button) {
		super(Texts.withoutDots(button.getMessage()), Icon.ARROW, button::onPress);
		this.button = button;
		this.active = button.active;
	}

	@Override
	protected @Nullable Component explanation() {
		return GameRow.tooltip(this.button);
	}

	@Override
	public void tick() {
		this.active = this.button.active;
	}
}
