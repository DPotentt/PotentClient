package io.github.dpotentt.potentclient.ui.menu;

import io.github.dpotentt.potentclient.ui.Texts;
import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Entrance;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.widget.Control;
import io.github.dpotentt.potentclient.ui.widget.HexButton;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/**
 * The buttons of the main menu and of the pause menu: large ones below each other, and a row of icons. It takes over the
 * buttons that the game made for the menu, and those that other mods put there.
 *
 * @param <T> what a large one looks like
 */
abstract class MenuButtons<T extends Control> {
	/** The Tab key goes through the large ones first, then through the icons, then to the rest. */
	private static final int ICONS = 1;
	static final int AFTER_ICONS = 2;
	private static final int ICON_STEP = HexButton.SIZE + 4;
	/** Buttons up to this width have only an icon. */
	private static final int ICON_WIDTH = 30;

	protected final Screen screen;
	protected final List<Line<T>> lines = new ArrayList<>();
	private final Consumer<AbstractWidget> add;
	private final Entrance entrance;
	private final GameButtons buttons;
	private final Set<GuiEventListener> known = new HashSet<>();
	private final List<AbstractWidget> icons = new ArrayList<>();

	/** One of the large ones. */
	static final class Line<T> {
		final Component name;
		final @Nullable AbstractButton button;
		final @Nullable Runnable action;
		final @Nullable Icon icon;
		private final boolean last;
		@Nullable T shown;

		private Line(Component name, @Nullable AbstractButton button, @Nullable Runnable action, @Nullable Icon icon, boolean last) {
			this.name = name;
			this.button = button;
			this.action = action;
			this.icon = icon;
			this.last = last;
		}
	}

	/** @param screen has the buttons of the game, which are hidden from now on */
	protected MenuButtons(Screen screen, Consumer<AbstractWidget> add, Entrance entrance) {
		this.screen = screen;
		this.add = add;
		this.entrance = entrance;
		this.known.addAll(screen.children());
		this.buttons = new GameButtons(screen.children());
		for (GuiEventListener widget : screen.children()) {
			if (widget instanceof AbstractButton || widget instanceof StringWidget) {
				((AbstractWidget) widget).setVisible(false);
			}
		}
	}

	/**
	 * The game builds a menu anew when the player comes back to it, and then the keyboard would be at the first line
	 * again. This way it stays where it was.
	 */
	static void rebuild(Screen menu, Runnable rebuild) {
		String place = menu.getFocused() instanceof AbstractWidget widget ? widget.getMessage().getString() : null;
		rebuild.run();
		// With the mouse in use, the game leaves the keyboard nowhere.
		if (place == null || menu.getFocused() == null) {
			return;
		}
		for (GuiEventListener child : menu.children()) {
			if (child instanceof AbstractWidget widget && widget.isActive() && widget.getMessage().getString().equals(place)) {
				menu.setFocused(widget);
				return;
			}
		}
	}

	/** Gives everything its place. */
	protected abstract void arrange();

	/** Takes one of the game's buttons, to use it elsewhere. @param key of its text */
	@Nullable AbstractButton take(String key) {
		return this.buttons.take(key);
	}

	/** Shows a button of the game as a large one, if the game has it. @param icon if this menu shows any */
	void line(@Nullable AbstractButton button, @Nullable Icon icon, boolean last) {
		if (button != null) {
			this.lines.add(new Line<>(Texts.withoutDots(button.getMessage()), button, null, icon, last));
		}
	}

	/** With another name than the game's. */
	void line(AbstractButton button, Component name, Icon icon) {
		this.lines.add(new Line<>(name, button, null, icon, false));
	}

	void line(Component name, Runnable action) {
		this.lines.add(new Line<>(name, null, action, null, false));
	}

	/** Shows a button of the game as an icon, if the game has it. */
	void icon(String key, Icon icon) {
		AbstractButton button = this.take(key);
		if (button != null) {
			this.icon(new GameIcon(icon, button));
		}
	}

	void icon(HexButton icon) {
		icon.setTabOrderGroup(ICONS);
		this.icons.add(this.added(icon));
	}

	/** Everything that nobody has asked for so far: buttons of other mods, and new ones of the game. */
	void rest() {
		this.buttons.rest().forEach(this::adopt);
	}

	private void adopt(AbstractButton button) {
		if (button.getWidth() <= ICON_WIDTH) {
			// Its icon is part of the button, so it stays as it is.
			button.setVisible(true);
			button.setTabOrderGroup(ICONS);
			this.icons.add(button);
		} else {
			button.setVisible(false);
			int end = this.lines.size();
			while (end > 0 && this.lines.get(end - 1).last) {
				end--;
			}
			this.lines.add(end, new Line<>(Texts.withoutDots(button.getMessage()), button, null, null, false));
		}
	}

	/** Puts something of our own on the screen, which has its place already. */
	<W extends AbstractWidget> W added(W widget) {
		this.known.add(widget);
		this.add.accept(widget);
		return widget;
	}

	/** Something that isn't a button of this menu is gone again. */
	void removed(AbstractWidget widget) {
		this.known.remove(widget);
	}

	/** What stands for a button of the game. */
	@Nullable T shown(@Nullable AbstractButton button) {
		for (Line<T> line : this.lines) {
			if (line.button == button) {
				return line.shown;
			}
		}
		return null;
	}

	protected final boolean hasIcons() {
		return !this.icons.isEmpty();
	}

	/** How wide the row of icons is. */
	protected final int iconsWidth() {
		return this.icons.size() * ICON_STEP - (ICON_STEP - HexButton.SIZE);
	}

	protected final void placeIcons(int left, int bottom) {
		int x = left;
		int y = bottom - HexButton.SIZE;
		for (AbstractWidget icon : this.icons) {
			icon.setPosition(x + (HexButton.SIZE - icon.getWidth()) / 2, y + (HexButton.SIZE - icon.getHeight()) / 2);
			x += ICON_STEP;
		}
	}

	/** Other mods can put buttons on the screen after it is built, and they get a place as well. */
	private void lookForNew() {
		if (this.screen.children().size() == this.known.size()) {
			return;
		}
		boolean found = false;
		for (GuiEventListener widget : List.copyOf(this.screen.children())) {
			if (this.known.add(widget) && widget instanceof AbstractButton button && !(widget instanceof Control)) {
				this.adopt(button);
				found = true;
			}
		}
		if (found) {
			this.arrange();
		}
	}

	/** Call this before the widgets are drawn. */
	void prepare(Canvas canvas) {
		this.lookForNew();
		int number = 1;
		for (Line<T> line : this.lines) {
			if (line.shown != null) {
				line.shown.enter(this.entrance.of(canvas, number++));
			}
		}
		for (AbstractWidget icon : this.icons) {
			float entered = this.entrance.of(canvas, number++);
			if (icon instanceof Control control) {
				control.enter(entered);
			} else {
				icon.setAlpha(entered);
			}
		}
	}
}
