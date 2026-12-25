package io.github.dpotentt.potentclient.ui.hub;

import io.github.dpotentt.potentclient.ui.OwnScreens;
import io.github.dpotentt.potentclient.ui.Texts;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.widget.ActionRow;
import io.github.dpotentt.potentclient.ui.widget.GameRow;
import io.github.dpotentt.potentclient.ui.widget.Row;
import java.util.List;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.options.OptionsScreen;

/** What the game's settings screen has besides the pages of the hub, such as the language and resource packs. */
final class MorePage extends Page {
	private static final Set<String> ELSEWHERE = Set.of("options.skinCustomisation", "options.sounds", "options.video",
			"options.controls", "options.chat", "options.accessibility", "options.online", "gui.done");

	private final Hub hub;
	private final Minecraft game;

	MorePage(Hub hub, Minecraft game) {
		super(Icon.DOTS, Texts.of("page.more"));
		this.hub = hub;
		this.game = game;
	}

	@Override
	protected void fill(List<Row> rows) {
		OptionsScreen screen = new OptionsScreen(this.hub, this.game.options);
		this.hub.build(screen);
		for (GuiEventListener widget : screen.children()) {
			if (widget instanceof AbstractButton button && !ELSEWHERE.contains(Texts.key(button.getMessage()))) {
				rows.add(GameRow.of(button, null));
			}
		}
		ActionRow original = new ActionRow(Texts.of("more.original"), Icon.ARROW,
				input -> OwnScreens.openOriginal(new OptionsScreen(this.hub, this.game.options)));
		original.hint(Texts.of("more.original.hint"));
		rows.add(original);
	}
}
