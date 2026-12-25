package io.github.dpotentt.potentclient.ui.hub;

import io.github.dpotentt.potentclient.ui.Texts;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.widget.GameRow;
import io.github.dpotentt.potentclient.ui.widget.Heading;
import io.github.dpotentt.potentclient.ui.widget.Row;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.OptionsList;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;
import net.minecraft.network.chat.Component;

/**
 * A page of the game's settings. The game builds its own page as always, only that it is never seen, and we show
 * what is on it. So nothing can be missing here, and what other mods add to a page is there as well.
 */
class GamePage extends Page {
	/** Buttons that only lead to other pages of the hub. */
	private static final Set<String> ELSEWHERE = Set.of("options.controls", "options.mouse_settings", "controls.keybinds");

	private final Hub hub;
	private final List<Supplier<? extends OptionsSubScreen>> makers;
	private List<OptionsSubScreen> screens = List.of();
	private boolean seen;

	/**
	 * @param key    of the page's name in the game's own texts
	 * @param makers of the game's pages that are shown on this one
	 */
	GamePage(Hub hub, Icon icon, String key, List<Supplier<? extends OptionsSubScreen>> makers) {
		super(icon, Hub.name(key));
		this.hub = hub;
		this.makers = makers;
	}

	@Override
	protected void fill(List<Row> rows) {
		this.screens = new ArrayList<>();
		for (Supplier<? extends OptionsSubScreen> maker : this.makers) {
			OptionsSubScreen screen = maker.get();
			this.hub.build(screen);
			this.screens.add(screen);
			if (this.makers.size() > 1) {
				rows.add(new Heading(screen.getTitle()));
			}
			if (screen.list != null) {
				for (OptionsList.AbstractEntry entry : screen.list.children()) {
					add(rows, entry);
				}
			}
			// Below its list, a page can have more than the button that closes it.
			for (GuiEventListener widget : screen.children()) {
				if (widget instanceof AbstractButton button && !Texts.key(button.getMessage()).equals("gui.done")) {
					rows.add(GameRow.of(button, null));
				}
			}
		}
	}

	private static void add(List<Row> rows, OptionsList.AbstractEntry entry) {
		if (entry instanceof OptionsList.HeaderEntry header) {
			// Without the underline that the game gives it.
			rows.add(new Heading(Component.literal(header.widget.getMessage().getString())));
		} else if (entry instanceof OptionsList.Entry options) {
			for (OptionsList.OptionInstanceWidget option : options.children) {
				AbstractWidget widget = option.widget();
				if (!ELSEWHERE.contains(Texts.key(widget.getMessage()))) {
					rows.add(GameRow.of(widget, option.optionInstance()));
				}
			}
		}
	}

	/** The game's own pages behind this one. */
	final List<OptionsSubScreen> screens() {
		return this.screens;
	}

	/** The game's pages also have work to do when they close, but only if they were open. */
	final void see() {
		this.seen = true;
	}

	@Override
	void tick() {
		this.screens.forEach(Screen::tick);
	}

	@Override
	void leave() {
		super.leave();
		if (this.seen) {
			this.seen = false;
			this.screens.forEach(Screen::removed);
		}
	}
}
