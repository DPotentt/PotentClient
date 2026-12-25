package io.github.dpotentt.potentclient.ui.menu;

import io.github.dpotentt.potentclient.ui.Texts;
import io.github.dpotentt.potentclient.ui.widget.GameRow;
import java.util.ArrayList;
import java.util.List;
//? if >=26.4
import net.minecraft.client.Minecraft;
//? end
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
//? if >=26.4
import net.minecraft.client.gui.screens.reporting.DraftIconButton;
import net.minecraft.client.multiplayer.chat.report.Report;
//? end
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/**
 * The buttons that the game has made for one of its menus. Ours look different, but they press these, so every
 * rule about when a button works stays the game's own.
 */
final class GameButtons {
	private final List<AbstractButton> buttons = new ArrayList<>();

	GameButtons(List<? extends GuiEventListener> widgets) {
		for (GuiEventListener widget : widgets) {
			if (widget instanceof AbstractButton button) {
				this.buttons.add(button);
			}
		}
	}

	/** @param key of the text on the button */
	@Nullable AbstractButton take(String key) {
		for (AbstractButton button : this.buttons) {
			if (Texts.key(button.getMessage()).equals(key)) {
				this.buttons.remove(button);
				return button;
			}
		}
		return null;
	}

	/** Buttons that nobody took: some of the game's that come and go, and those of other mods. */
	List<AbstractButton> rest() {
		return List.copyOf(this.buttons);
	}

	/** What the game would explain about a button at the moment. */
	static @Nullable Component hint(AbstractWidget widget) {
		//? if >=26.4
		if (widget instanceof DraftIconButton button && hasDraft(button)) {
			return GameRow.text(button.draftTooltip);
		}
		//? end
		return GameRow.text(widget.tooltip.get());
	}

	/** Whether leaving now would lose a report about another player that isn't sent yet. */
	static boolean hasDraft(AbstractWidget widget) {
		//? if >=26.4
		Report draft = Minecraft.getInstance().getReportingContext().getDraftReport();
		return draft != null && widget instanceof DraftIconButton button && button.isRelevant.test(draft);
		//? else
		//- // These versions ask after the button was pressed.
		//- return false;
		//? end
	}
}
