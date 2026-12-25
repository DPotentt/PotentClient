package io.github.dpotentt.potentclient.gametest;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.dpotentt.potentclient.ui.Texts;
import io.github.dpotentt.potentclient.ui.widget.InfoRow;
import io.github.dpotentt.potentclient.ui.widget.Row;
import io.github.dpotentt.potentclient.ui.widget.ScrollList;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ComponentPath;
import net.minecraft.client.gui.components.AbstractWidget;
//? if >=26.1
import net.minecraft.client.gui.components.PopupScreen;
//? else
//- import net.minecraft.client.gui.screens.DemoIntroScreen;
//? end
//? if <=26.1.2
//- import net.minecraft.client.gui.components.events.ContainerEventHandler;
//? end
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.input.InputQuirks;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.network.chat.Component;
//? if >=26.3
import org.lwjgl.sdl.SDLKeyboard;
//? end

/** What a player does with the mouse, and what they can see. */
final class Steps {
	private final ClientGameTestContext context;

	Steps(ClientGameTestContext context) {
		this.context = context;
	}

	static void check(boolean condition, String message) {
		if (!condition) {
			throw new AssertionError(message);
		}
	}

	/** Goes to a page of the window. The buttons at its top change which pages there are. @param tab the translation key of its name */
	void goTo(String tab) {
		for (String section : new String[] {"potent-client.page.mods", "options.title"}) {
			if (this.has(tab)) {
				break;
			}
			this.click(section);
		}
		this.click(tab);
	}

	boolean has(String translationKey) {
		String text = name(Component.translatable(translationKey));
		return this.context.computeOnClient(game -> game.gui.screen() != null
				&& Layout.widgets(game.gui.screen()).stream().anyMatch(widget -> name(widget.getMessage()).equals(text)));
	}

	/** Clicks the button with the real mouse position, so it also has to be where it is drawn. */
	void click(String translationKey) {
		this.click(translationKey, InputConstants.MOUSE_BUTTON_LEFT);
	}

	void click(String translationKey, int button) {
		this.pointAt(translationKey);
		this.context.getInput().pressMouse(button);
		this.context.waitTick();
	}

	/** Moves the mouse to the middle of something. @return where that is in GUI pixels */
	double[] pointAt(String translationKey) {
		double[] middle = this.context.computeOnClient(game -> {
			AbstractWidget widget = find(game, translationKey);
			return new double[] {widget.getX() + widget.getWidth() / 2.0, widget.getY() + widget.getHeight() / 2.0};
		});
		this.pointAt(middle[0], middle[1]);
		return middle;
	}

	/** Moves the mouse to a place in GUI pixels. */
	void pointAt(double x, double y) {
		double scale = this.context.computeOnClient(game -> (double) game.getWindow().getGuiScale());
		this.context.getInput().setCursorPos(x * scale, y * scale);
		this.context.waitTick();
	}

	/** Moves the mouse there with its left button held down, like a hand does, and doesn't let go. */
	void drag(double fromX, double fromY, double toX, double toY) {
		this.pointAt(fromX, fromY);
		this.context.getInput().holdMouse(InputConstants.MOUSE_BUTTON_LEFT);
		this.context.waitTick();
		for (int i = 1; i <= 5; i++) {
			this.pointAt(fromX + (toX - fromX) * i / 5, fromY + (toY - fromY) * i / 5);
		}
	}

	void drop() {
		this.context.getInput().releaseMouse(InputConstants.MOUSE_BUTTON_LEFT);
		this.context.waitTick();
	}

	/** Moves the knob of a slider. @param to 0 for the left end, and 1 for the right one */
	void slide(String name, double to) {
		this.reach(name);
		double[] track = this.context.computeOnClient(game -> {
			Row row = row(game, name);
			double width = Math.clamp(row.getWidth() * 0.27, 70, 120);
			return new double[] {row.getRight() - 9 - width, row.getY() + row.getHeight() / 2.0, width};
		});
		this.drag(track[0] + track[2] / 2, track[1], track[0] + track[2] * to, track[1]);
		this.drop();
	}

	/** Clicks a line of the settings, after scrolling to it with the wheel. @param name as the player reads it */
	void clickRow(String name) {
		double[] point = this.reach(name);
		this.context.getInput().setCursorPos(point[0], point[1]);
		this.context.waitTick();
		this.context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
		this.context.waitTick();
	}

	/** What a line says on its right side, after scrolling to it. */
	String value(String name) {
		this.reach(name);
		return this.context.computeOnClient(game -> ((InfoRow) row(game, name)).value().getString());
	}

	/** @return the middle of the line in real pixels, once it is visible */
	double[] reach(String name) {
		for (int turns = 0; turns < 200; turns++) {
			double[] found = this.context.computeOnClient(game -> {
				ScrollList list = list(game);
				Row row = row(game, name);
				double scale = game.getWindow().getGuiScale();
				double middle = row.getY() + row.getHeight() / 2.0;
				double turn = middle < list.getY() + 4 ? 1 : middle > list.getBottom() - 4 ? -1 : 0;
				return new double[] {(row.getX() + row.getWidth() - 40) * scale, middle * scale, turn,
					(list.getX() + 30) * scale, (list.getY() + 30) * scale};
			});
			if (found[2] == 0) {
				return found;
			}
			this.context.getInput().setCursorPos(found[3], found[4]);
			this.context.getInput().scroll(found[2]);
			// The list glides there.
			this.context.waitTicks(3);
		}
		throw new AssertionError("\"" + name + "\" can't be reached by scrolling");
	}

	static ScrollList list(Minecraft game) {
		Screen screen = game.gui.screen();
		check(screen != null, "a screen is open");
		return screen.children().stream().filter(ScrollList.class::isInstance).map(ScrollList.class::cast).findFirst()
				.orElseThrow(() -> new AssertionError("there is no list on " + screen.getClass().getSimpleName()));
	}

	static Row row(Minecraft game, String name) {
		return list(game).rows().stream().filter(row -> row.getMessage().getString().equals(name)).findFirst()
				.orElseThrow(() -> new AssertionError("\"" + name + "\" isn't in the list"));
	}

	/** Clicks into a line. @param fromRight how far from its right end, in GUI pixels */
	void clickRow(String name, double fromRight, int button) {
		this.reach(name);
		double[] point = this.context.computeOnClient(game -> {
			Row row = row(game, name);
			return new double[] {row.getRight() - fromRight, row.getY() + row.getHeight() / 2.0};
		});
		this.pointAt(point[0], point[1]);
		this.context.getInput().pressMouse(button);
		this.context.waitTick();
	}

	boolean hasRow(String name) {
		return this.context.computeOnClient(game -> list(game).rows().stream().anyMatch(row -> row.getMessage().getString().equals(name)));
	}

	/** Presses the Tab key until the keyboard is at something. @param name as the player reads it */
	void tabTo(String name) {
		this.context.runOnClient(game -> {
			for (int i = 0; i < 200; i++) {
				Layout.key(game, InputConstants.KEY_TAB, Layout.TAB);
				ComponentPath path = game.gui.screen().getCurrentFocusPath();
				if (path != null && leaf(path) instanceof AbstractWidget widget && widget.getMessage().getString().equals(name)) {
					return;
				}
			}
			throw new AssertionError("the Tab key doesn't reach \"" + name + "\"");
		});
		this.context.waitTick();
	}

	void key(int key) {
		this.context.getInput().pressKey(key);
		this.context.waitTick();
	}

	/** Leaves the screen with Escape. @param to the screen that should be there afterwards */
	void escapeTo(Class<? extends Screen> to) {
		this.key(InputConstants.KEY_ESCAPE);
		this.context.waitForScreen(to);
		this.context.waitTick();
	}

	/** Writes into the search field, wherever the keyboard is. */
	void search(String text) {
		this.press(InputConstants.KEY_F, InputQuirks.EDIT_SHORTCUT_KEY_MODIFIER);
		this.context.getInput().typeChars(text);
		this.context.waitTick();
	}

	/** Presses a key together with Ctrl or Shift, which the test library doesn't tell the game. */
	void press(int key, int modifiers) {
		this.context.runOnClient(game -> {
			KeyEvent event = new KeyEvent(key, SDLKeyboard.SDL_GetKeyFromScancode(key, (short) 0, false), modifiers, false);
			game.keyboardHandler.keyPress(game.getWindow().handle(), 1, event);
			game.keyboardHandler.keyPress(game.getWindow().handle(), 0, event);
		});
		this.context.waitTick();
	}

	/** Potent Client leaves out the dots that the game puts behind some names. */
	static String name(Component text) {
		return Texts.withoutDots(text).getString();
	}

	static AbstractWidget find(Minecraft game, String translationKey) {
		String text = name(Component.translatable(translationKey));
		Screen screen = game.gui.screen();
		check(screen != null, "a screen is open");
		return Layout.widgets(screen).stream()
				.filter(widget -> name(widget.getMessage()).equals(text))
				.findFirst()
				.orElseThrow(() -> new AssertionError("\"" + text + "\" isn't on " + screen.getClass().getSimpleName()));
	}

	/** What the narrator says about the whole screen. */
	static String narration(Minecraft game) {
		Screen screen = game.gui.screen();
		return screen == null ? "" : screen.getNarrationMessage().getString();
	}

	void size(int[] size) {
		this.context.getInput().resizeWindow(size[0], size[1]);
		this.context.runOnClient(game -> game.options.guiScale().set(size[2]));
		this.context.waitTick();
		int scale = this.context.computeOnClient(game -> game.getWindow().getGuiScale());
		check(scale == size[2], "the GUI scale is " + size[2] + " in a window of " + size[0] + "×" + size[1]);
	}

	/** Every widget is inside the window, and the given one covers none of the others. */
	void nothingOverlaps(String translationKey) {
		this.context.runOnClient(game -> {
			Screen screen = game.gui.screen();
			AbstractWidget own = find(game, translationKey);
			for (AbstractWidget widget : Layout.widgets(screen)) {
				String name = "\"" + widget.getMessage().getString() + "\"";
				if (widget == own) {
					check(widget.getX() >= 0 && widget.getY() >= 0
							&& widget.getRight() <= screen.width && widget.getBottom() <= screen.height,
							name + " is inside the window");
				} else {
					check(!widget.getRectangle().overlaps(own.getRectangle()), name + " is covered by the new button");
				}
			}
		});
	}

	/** Opens the demo world from the main menu. */
	void enterWorld() {
		this.click("menu.playdemo");
		// The demo explains itself about a second after the start.
		//? if >=26.1
		this.context.waitFor(game -> game.level != null && game.gui.screen() instanceof PopupScreen, 20 * 120);
		//? else
		//- this.context.waitFor(game -> game.level != null && game.screen instanceof DemoIntroScreen, 20 * 120);
		//? end
		this.context.setScreen(() -> null);
		this.context.waitTicks(5);
	}

	/**
	 * The test library puts off closing a world until its own step is over, but the demo's title screen
	 * can't open before the world is closed. So the game presses this button itself, between two steps.
	 */
	void leaveWorld() {
		this.context.runOnClient(game -> {
			AbstractWidget button = find(game, "menu.returnToMenu");
			MouseButtonInfo left = new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0);
			game.schedule(() -> button.onClick(new MouseButtonEvent(button.getX(), button.getY(), left), false));
		});
		this.context.waitForScreen(TitleScreen.class);
	}

	void screenshot(String name, int[] size) {
		this.context.takeScreenshot(name + "-" + size[0] + "x" + size[1] + "-scale" + size[2]);
	}

	/** What the keyboard is at. */
	static GuiEventListener leaf(ComponentPath path) {
		//? if >=26.2
		return path.leafComponent();
		//? else
		//- return path instanceof ComponentPath.Path(ContainerEventHandler container, ComponentPath child) ? leaf(child) : path.component();
		//? end
	}
}
