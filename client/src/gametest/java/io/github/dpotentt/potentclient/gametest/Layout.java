package io.github.dpotentt.potentclient.gametest;

import static io.github.dpotentt.potentclient.gametest.Steps.check;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.dpotentt.potentclient.ui.widget.Heading;
import io.github.dpotentt.potentclient.ui.widget.Row;
import io.github.dpotentt.potentclient.ui.widget.ScrollList;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import net.minecraft.client.InputType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;

/** Looks at a screen like a player would: can everything be seen, read and reached, with the mouse and with the keyboard? */
final class Layout {
	static final int TAB = 9;

	private Layout() {
	}

	static List<AbstractWidget> widgets(Screen screen) {
		return screen.children().stream().filter(AbstractWidget.class::isInstance).map(AbstractWidget.class::cast)
				.filter(AbstractWidget::isVisible).toList();
	}

	/** @param where is part of the message if something is wrong */
	static void inspect(Minecraft game, String where) {
		Screen screen = game.gui.screen();
		check(screen != null, where + ": a screen is open");
		usedMouse(game);
		List<AbstractWidget> widgets = widgets(screen);
		check(!widgets.isEmpty(), where + ": there is something on the screen");
		for (int i = 0; i < widgets.size(); i++) {
			AbstractWidget widget = widgets.get(i);
			String name = where + ": " + describe(widget);
			check(widget.getWidth() > 0 && widget.getHeight() > 0, name + " has a size");
			check(widget.getX() >= 0 && widget.getY() >= 0 && widget.getRight() <= screen.width && widget.getBottom() <= screen.height,
					name + " is inside of " + screen.width + "×" + screen.height);
			for (AbstractWidget other : widgets.subList(0, i)) {
				check(!widget.getRectangle().overlaps(other.getRectangle()), name + " covers " + describe(other));
			}
			double x = widget.getX() + widget.getWidth() / 2.0;
			double y = widget.getY() + widget.getHeight() / 2.0;
			GuiEventListener under = screen.getChildAt(x, y).orElse(null);
			check(under == (widget.isActive() ? widget : null), name + " is what the mouse finds there, not " + under);
			hasText(widget.getMessage(), name);
			if (widget instanceof ScrollList list) {
				rows(list, where);
			}
		}
		hasText(screen.getTitle(), where);
		String narration = Steps.narration(game);
		check(!narration.contains("potent-client."), where + ": a text is missing for the narrator: " + narration);
	}

	/** The game only asks what is under the mouse if the mouse was used last, and not a key. */
	private static void usedMouse(Minecraft game) {
		game.setLastInputType(InputType.MOUSE);
	}

	/** The character stands between the edge and the large buttons, which are a little to the right of the middle. */
	static void hasRoomForTheCharacter(Minecraft game, String where) {
		Screen screen = game.gui.screen();
		AbstractWidget button = Steps.find(game, "menu.singleplayer");
		check(button.getX() >= 90, where + ": there is room for the character: " + button.getX());
		int center = button.getX() + button.getWidth() / 2;
		check(center > screen.width / 2 && center < screen.width * 0.6, where + ": the buttons are slightly to the right: " + center);
	}

	private static void rows(ScrollList list, String where) {
		check(!list.rows().isEmpty(), where + ": the list has lines");
		for (Row row : list.rows()) {
			String name = where + ": the line " + describe(row);
			check(!row.getMessage().getString().isBlank(), name + " has a name");
			check(row.getWidth() > 0 && row.getX() >= list.getX() && row.getRight() <= list.getRight(), name + " is inside of the list");
			hasText(row.getMessage(), name);
			if (row.hint() != null) {
				hasText(row.hint(), name + " (its explanation)");
			}
		}
	}

	/** Where a text is missing, the game shows its key. */
	private static void hasText(Component text, String where) {
		if (text.getContents() instanceof TranslatableContents translatable) {
			check(Language.getInstance().has(translatable.getKey()) || translatable.getFallback() != null,
					where + ": there is no text for " + translatable.getKey());
			for (Object part : translatable.getArgs()) {
				if (part instanceof Component component) {
					hasText(component, where);
				}
			}
		}
		check(!text.getString().contains("potent-client."), where + ": a text is missing: " + text.getString());
		text.getSiblings().forEach(part -> hasText(part, where));
	}

	private static String describe(AbstractWidget widget) {
		return "\"" + widget.getMessage().getString() + "\" (" + widget.getClass().getSimpleName() + " at " + widget.getX() + ", " + widget.getY()
				+ ", " + widget.getWidth() + "×" + widget.getHeight() + ")";
	}

	/**
	 * Goes through the whole screen with the Tab key. Everything that can be used has to have its turn, and in a list
	 * it has to be visible by then.
	 */
	static void reachWithTab(Minecraft game, String where) {
		Screen screen = game.gui.screen();
		Set<GuiEventListener> reached = Collections.newSetFromMap(new IdentityHashMap<>());
		screen.clearFocus();
		while (true) {
			key(game, InputConstants.KEY_TAB, TAB);
			check(screen.getCurrentFocusPath() != null, where + ": the Tab key goes somewhere");
			GuiEventListener now = Steps.leaf(screen.getCurrentFocusPath());
			if (!reached.add(now)) {
				break;
			}
			if (screen.getFocused() instanceof ScrollList list && now instanceof Row row) {
				int top = list.topOf(row) - (int) list.scrollAmount();
				check(top >= 0 && top + Math.min(row.getHeight(), list.getHeight()) <= list.getHeight(),
						where + ": " + describe(row) + " is visible when the keyboard gets there");
			}
		}
		List<AbstractWidget> wanted = new ArrayList<>();
		for (AbstractWidget widget : widgets(screen)) {
			if (widget instanceof ScrollList list) {
				list.rows().stream().filter(row -> !(row instanceof Heading)).forEach(wanted::add);
			} else {
				wanted.add(widget);
			}
		}
		for (AbstractWidget widget : wanted) {
			check(reached.contains(widget) == widget.isActive(),
					where + ": the keyboard can" + (widget.isActive() ? "'t" : "") + " reach " + describe(widget));
		}
		screen.clearFocus();
	}

	/** Like a real key, but without waiting for the next picture. */
	static void key(Minecraft game, int key, int shortcut) {
		KeyEvent event = new KeyEvent(key, shortcut, 0, false);
		game.keyboardHandler.keyPress(game.getWindow().handle(), 1, event);
		game.keyboardHandler.keyPress(game.getWindow().handle(), 0, event);
	}
}
