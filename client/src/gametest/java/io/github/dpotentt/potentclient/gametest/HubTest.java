package io.github.dpotentt.potentclient.gametest;

import static io.github.dpotentt.potentclient.gametest.Steps.check;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.dpotentt.potentclient.PotentClient;
import io.github.dpotentt.potentclient.settings.ClientSettings;
import io.github.dpotentt.potentclient.ui.OwnScreens;
import io.github.dpotentt.potentclient.ui.draw.Motion;
import io.github.dpotentt.potentclient.ui.editor.HudEditor;
import io.github.dpotentt.potentclient.ui.hub.Hub;
import io.github.dpotentt.potentclient.ui.menu.MainMenu;
import io.github.dpotentt.potentclient.ui.widget.Hint;
import io.github.dpotentt.potentclient.ui.widget.KeyRow;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.client.InputType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.LanguageSelectScreen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;
import net.minecraft.client.input.InputQuirks;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ParticleStatus;

/** The settings: nothing from the game's own ones is missing, and every kind of line works with the mouse and with the keyboard. */
public final class HubTest extends GameTest {
	private static final int LEFT = InputConstants.MOUSE_BUTTON_LEFT;
	private static final int RIGHT = InputConstants.MOUSE_BUTTON_RIGHT;
	private static final int CTRL = InputQuirks.EDIT_SHORTCUT_KEY_MODIFIER;
	private static final int SHIFT = 1;
	private static final int KEY_RETURN = 13;

	@Override
	protected void run() {
		this.steps.size(new int[] {1280, 720, 3});
		this.nothingIsMissing("in the main menu");
		this.context.setScreen(MainMenu::new);
		this.withTheMouse();
		this.withTheKeyboard();
		this.changesTheGuiScale();
		this.betweenPages();
		this.searches();
		this.changesKeys();
		this.savesEverything();
		this.enterWorld();
		this.nothingIsMissing("in a world");
		this.waitsForTheMouse();
		this.newKeyWorks();
		this.leaveWorld();
	}

	/** Goes through all pages of the game's own settings, and looks for everything on them in ours. */
	private void nothingIsMissing(String where) {
		// The game itself has two names for this one.
		Map<String, String> other = Map.of("Chunk Fade", "Chunk Fade Time");
		Set<String> ours = new HashSet<>();
		for (Hub.Place place : Hub.Place.values()) {
			this.context.setScreen(() -> new Hub(null, place));
			this.context.waitTick();
			this.context.runOnClient(game -> {
				Layout.widgets(game.gui.screen()).forEach(widget -> ours.add(widget.getMessage().getString()));
				Steps.list(game).rows().forEach(row -> ours.add(row.getMessage().getString()));
			});
		}
		Map<String, String> original = this.context.computeOnClient(game -> {
			OptionsScreen first = new OptionsScreen(game.gui.screen(), game.options);
			OwnScreens.openOriginal(first);
			Map<String, String> found = new LinkedHashMap<>();
			collect(game, first, found, new HashSet<>());
			for (KeyMapping key : game.options.keyMappings) {
				found.put(Component.translatable(key.getName()).getString(), "Key Binds");
			}
			return found;
		});
		check(original.size() > 120, "the game's own settings have a lot in them, not only " + original.size() + " things");
		List<String> missing = original.entrySet().stream().filter(one -> !ours.contains(other.getOrDefault(one.getKey(), one.getKey())))
				.map(one -> "\"" + one.getKey() + "\" (" + one.getValue() + ")").toList();
		check(missing.isEmpty(), where + ", our settings don't have " + missing);
		this.context.setScreen(() -> null);
		this.context.waitTick();
	}

	/** The pages open each other. @param found gets every name on them, with the name of the page */
	private static void collect(Minecraft game, Screen page, Map<String, String> found, Set<Class<?>> seen) {
		List<AbstractWidget> widgets = new ArrayList<>(Layout.widgets(page));
		if (page instanceof OptionsSubScreen options && options.list != null) {
			for (GuiEventListener entry : options.list.children()) {
				((ContainerEventHandler) entry).children().stream().filter(AbstractWidget.class::isInstance)
						.map(AbstractWidget.class::cast).forEach(widgets::add);
			}
		}
		for (AbstractWidget widget : widgets) {
			String text = widget.getMessage().getString();
			boolean canBeUsed = widget instanceof AbstractButton || widget instanceof AbstractSliderButton;
			if (!canBeUsed || text.equals("Done")) {
				continue;
			}
			// A button is called "Particles: All", or "Language..."
			found.putIfAbsent(text.replaceFirst("(: .*|\\.\\.\\.)$", ""), page.getTitle().getString());
			if (widget instanceof AbstractButton button && button.isActive() && text.endsWith("...")) {
				button.onPress(new KeyEvent(InputConstants.KEY_RETURN, KEY_RETURN, 0, false));
				Screen next = game.gui.screen();
				if (next instanceof OptionsSubScreen && !(next instanceof LanguageSelectScreen) && seen.add(next.getClass())) {
					collect(game, next, found, seen);
				}
				game.gui.setScreen(page);
			}
		}
	}

	private <T> T option(Function<Options, OptionInstance<T>> which) {
		return this.context.computeOnClient(game -> which.apply(game.options).get());
	}

	private void withTheMouse() {
		this.openPage("options.video");
		this.steps.clickRow("Particles");
		check(this.option(Options::particles) == ParticleStatus.DECREASED, "a click goes to the next value");
		this.steps.clickRow("Particles", 40, RIGHT);
		check(this.option(Options::particles) == ParticleStatus.ALL, "the right button goes back");
		double arrow = this.context.computeOnClient(game ->
				Math.clamp(Steps.row(game, "Particles").getWidth() * 0.36, 88, 150));
		this.steps.clickRow("Particles", arrow, LEFT);
		check(this.option(Options::particles) == ParticleStatus.MINIMAL, "the left arrow goes back as well, to the last value");

		this.steps.slide("FOV", 1.4);
		check(this.option(Options::fov) == 110, "a slider goes up to its end, also with the mouse beyond it");
		this.steps.slide("FOV", 0.5);
		check(this.option(Options::fov) == 70, "a slider has its middle in the middle, not at " + this.option(Options::fov));
		this.steps.slide("FOV", -0.4);
		check(this.option(Options::fov) == 30, "a slider goes down to its other end");
		this.steps.clickRow("FOV", 200, LEFT);
		check(this.option(Options::fov) == 30, "a click on the name of a slider changes nothing");

		// Those that make the game work a lot only change when the mouse lets go.
		int before = this.option(Options::renderDistance);
		this.steps.slide("Render Distance", 1);
		check(this.option(Options::renderDistance) > before, "the render distance has changed");
		this.done();
	}

	private void withTheKeyboard() {
		this.openPage("options.video");
		boolean vsync = this.option(Options::enableVsync);
		this.steps.tabTo("VSync");
		this.steps.key(InputConstants.KEY_RETURN);
		check(this.option(Options::enableVsync) != vsync, "Enter turns a switch");
		this.steps.key(InputConstants.KEY_SPACE);
		check(this.option(Options::enableVsync) == vsync, "the space key does the same");

		this.steps.tabTo("Particles");
		this.steps.key(InputConstants.KEY_RIGHT);
		check(this.option(Options::particles) == ParticleStatus.ALL, "the right key goes on, and starts again after the last value");
		this.steps.key(InputConstants.KEY_LEFT);
		check(this.option(Options::particles) == ParticleStatus.MINIMAL, "the left key goes back");

		int distance = this.option(Options::renderDistance);
		this.steps.tabTo("Render Distance");
		this.steps.key(InputConstants.KEY_LEFT);
		this.steps.key(InputConstants.KEY_LEFT);
		check(this.option(Options::renderDistance) == distance, "the render distance waits for more keys");
		this.context.waitTicks(16);
		check(this.option(Options::renderDistance) == distance - 2, "after a moment it changes");
		// Whoever leaves before that has still made their choice.
		this.steps.key(InputConstants.KEY_LEFT);
		this.steps.escapeTo(MainMenu.class);
		check(this.option(Options::renderDistance) == distance - 3, "leaving doesn't lose the last change");
	}

	/** Everything on the screen moves then. */
	private void changesTheGuiScale() {
		this.openPage("options.video");
		this.steps.tabTo("GUI Scale");
		this.steps.key(InputConstants.KEY_LEFT);
		check(this.option(Options::guiScale) == 2, "the GUI scale is smaller");
		this.context.waitTick();
		String at = this.context.computeOnClient(game -> {
			Layout.inspect(game, "after the change");
			return Steps.list(game).getFocused() instanceof AbstractWidget row ? row.getMessage().getString() : "nothing";
		});
		check(at.equals("GUI Scale"), "the keyboard is still at the same line, not at " + at);
		this.steps.key(InputConstants.KEY_RIGHT);
		check(this.option(Options::guiScale) == 3, "the GUI scale is as before");

		// As on the game's own page.
		this.context.getInput().holdControl();
		this.context.getInput().scroll(-1);
		this.context.getInput().releaseControl();
		this.context.waitTick();
		check(this.option(Options::guiScale) == 2, "Ctrl and the wheel change it as well");
		this.done();
		this.steps.size(new int[] {1280, 720, 3});
	}

	private boolean isAt(String page) {
		return this.context.computeOnClient(Steps::narration).contains(page);
	}

	private double scrolled() {
		return this.context.computeOnClient(game -> Steps.list(game).scrollAmount());
	}

	private void betweenPages() {
		this.openPage("options.video");
		this.steps.press(InputConstants.KEY_TAB, CTRL);
		check(this.isAt("Music & Sounds"), "Ctrl and Tab go to the next page");
		this.steps.press(InputConstants.KEY_TAB, CTRL | SHIFT);
		check(this.isAt("Video Settings"), "with Shift they go back");

		this.steps.tabTo("FOV");
		this.steps.key(InputConstants.KEY_END);
		double end = this.context.computeOnClient(game -> (double) Steps.list(game).maxScrollAmount());
		check(end > 0 && this.scrolled() == end, "the End key goes to the end");
		this.steps.key(InputConstants.KEY_HOME);
		check(this.scrolled() == 0, "the Home key goes to the beginning");
		this.steps.key(InputConstants.KEY_PAGEDOWN);
		check(this.scrolled() > 0 && this.scrolled() < end, "there are several pages between them");
		this.done();

		// It opens where the player was.
		this.steps.key(InputConstants.KEY_RSHIFT);
		this.context.waitForScreen(Hub.class);
		check(this.isAt("Video Settings"), "the settings open at the page where the player was last");
		this.done();
	}

	private void searches() {
		this.openPage("options.video");
		this.steps.search("FOV");
		check(this.steps.hasRow("FOV") && this.steps.hasRow("FOV Effects"), "the search finds lines of several pages");
		check(!this.steps.hasRow("VSync"), "the search leaves out the rest");
		this.steps.key(InputConstants.KEY_ESCAPE);
		check(this.isOpen(Hub.class) && this.steps.hasRow("VSync"), "Escape first ends the search");

		this.steps.search("bobbing");
		boolean before = this.option(Options::bobView);
		this.steps.clickRow("View Bobbing");
		check(this.option(Options::bobView) != before, "what the search has found can be used");
		this.steps.key(InputConstants.KEY_ESCAPE);

		this.steps.search("no such thing");
		check(this.context.computeOnClient(game -> Steps.list(game).rows().isEmpty()), "nothing is found if there is nothing");
		this.steps.key(InputConstants.KEY_ESCAPE);
		this.steps.escapeTo(MainMenu.class);
	}

	private String key(Function<Options, KeyMapping> which) {
		return this.context.computeOnClient(game -> which.apply(game.options).saveString());
	}

	private String jump() {
		return this.key(options -> options.keyJump);
	}

	private void bind(String name, int key) {
		this.steps.clickRow(name);
		check(this.context.computeOnClient(game -> Steps.row(game, name) instanceof KeyRow row && row.capturesInput()), "\"" + name + "\" waits for a key");
		this.steps.key(key);
	}

	private void changesKeys() {
		this.openPage("controls.keybinds");
		check(!this.context.computeOnClient(game -> Steps.row(game, "Reset Keys").isActive()), "there is nothing to reset yet");
		this.bind("Jump", InputConstants.KEY_K);
		check(this.jump().equals("key.keyboard.k"), "the new key is there: " + this.jump());

		this.bind("Jump", InputConstants.KEY_E);
		this.context.runOnClient(game -> {
			KeyRow row = (KeyRow) Steps.row(game, "Jump");
			String hint = row.hint() == null ? "" : row.hint().getString();
			check(row.isShared() && hint.contains("Open/Close Inventory"), "it says what else the key does: " + hint);
		});

		// Keys that do something on this screen otherwise.
		this.bind("Jump", InputConstants.KEY_RSHIFT);
		check(this.isOpen(Hub.class) && this.jump().equals("key.keyboard.right.shift"), "it also takes the key that closes the settings");
		this.bind("Jump", InputConstants.KEY_TAB);
		check(this.jump().equals("key.keyboard.tab"), "it also takes the Tab key: " + this.jump());
		this.steps.clickRow("Jump");
		this.context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_MIDDLE);
		this.context.waitTick();
		check(this.jump().equals("key.mouse.middle"), "it also takes a mouse button: " + this.jump());
		this.bind("Jump", InputConstants.KEY_ESCAPE);
		check(this.isOpen(Hub.class) && this.jump().equals("key.keyboard.unknown"), "with Escape there is no key for it: " + this.jump());

		this.steps.tabTo("Jump");
		this.steps.key(InputConstants.KEY_DELETE);
		check(this.jump().equals("key.keyboard.space"), "the Delete key brings the first key back: " + this.jump());
		this.bind("Jump", InputConstants.KEY_K);
		double arrow = this.context.computeOnClient(game -> Math.clamp(Steps.row(game, "Jump").getWidth() * 0.36, 88, 150));
		this.steps.clickRow("Jump", 9 + arrow + 9, LEFT);
		check(this.jump().equals("key.keyboard.space"), "the arrow brings the first key back: " + this.jump());

		this.bind("Jump", InputConstants.KEY_K);
		this.bind("Sneak", InputConstants.KEY_J);
		this.steps.clickRow("Reset Keys");
		check(this.jump().equals("key.keyboard.space") && this.key(options -> options.keyShift).equals("key.keyboard.left.shift"),
				"all keys are as in the beginning");
		check(!this.context.computeOnClient(game -> Steps.row(game, "Reset Keys").isActive()), "there is nothing to reset any more");
		this.bind("Jump", InputConstants.KEY_K);
		this.done();

		// This time the settings open here at once, so none of the game's own pages is there to save anything.
		this.steps.key(InputConstants.KEY_RSHIFT);
		this.context.waitForScreen(Hub.class);
		check(this.isAt("Key Binds"), "the settings open at the key binds again");
		this.bind("Sneak", InputConstants.KEY_J);
		this.done();
	}

	private void savesEverything() {
		String saved;
		try {
			saved = Files.readString(Path.of("options.txt"));
		} catch (IOException e) {
			throw new AssertionError(e);
		}
		int distance = this.option(Options::renderDistance);
		for (String line : List.of("bobView:false", "particles:2", "fov:-1.0", "renderDistance:" + distance, "key_key.jump:key.keyboard.k",
				"key_key.sneak:key.keyboard.j")) {
			check(saved.lines().anyMatch(line::equals), "options.txt has " + line + " in it");
		}
	}

	/** While playing, a screen opens with the mouse in the middle. Nobody pointed at what is there, so it doesn't react yet. */
	private void waitsForTheMouse() {
		this.openWhilePlaying(() -> new HudEditor(null));
		this.openWhilePlaying(() -> new Hub(null, Hub.Place.CLIENT));
		double[] middle = this.context.computeOnClient(game -> {
			Screen screen = game.gui.screen();
			double x = screen.width / 2.0;
			double y = screen.height / 2.0;
			check(Steps.list(game).rows().stream().anyMatch(row -> row.hint() != null
					&& x > row.getX() && x < row.getRight() && y > row.getY() && y < row.getBottom()),
					"there is a line with an explanation in the middle");
			return new double[] {x, y};
		});
		long later = System.nanoTime() + 700_000_000;
		this.context.waitFor(game -> System.nanoTime() > later);
		check(!this.isExplaining(), "there is no explanation yet");
		// The game only learns from the first movement where the mouse is.
		this.steps.pointAt(middle[0] + 1, middle[1]);
		this.steps.pointAt(middle[0] + 10, middle[1]);
		this.context.waitFor(game -> this.isExplaining());

		this.openWhilePlaying(() -> new Hub(null, Hub.Place.CLIENT));
		List<Boolean> before = this.ownSwitches();
		this.context.getInput().pressMouse(LEFT);
		this.context.waitTick();
		check(!this.ownSwitches().equals(before), "a click works at once");
		this.context.getInput().pressMouse(LEFT);
		this.context.waitTick();
		check(this.ownSwitches().equals(before), "a second click changes it back");
		this.context.setScreen(() -> null);
		this.context.waitTick();
	}

	/** The test library keeps the game from taking the mouse and from putting it into the middle, so this does both. */
	private void openWhilePlaying(Supplier<Screen> screen) {
		this.context.setScreen(() -> null);
		this.context.runOnClient(game -> Hidden.set(MouseHandler.class, game.mouseHandler, "mouseGrabbed", true));
		this.context.setScreen(screen);
		this.context.runOnClient(game -> {
			Hidden.set(MouseHandler.class, game.mouseHandler, "xpos", game.getWindow().getScreenWidth() / 2.0);
			Hidden.set(MouseHandler.class, game.mouseHandler, "ypos", game.getWindow().getScreenHeight() / 2.0);
			//? if >=26.4
			game.mouseHandler.resetInputTypeAnchor();
			//? end
		});
		this.context.waitTicks(2);
		this.context.runOnClient(game -> check(Layout.widgets(game.gui.screen()).stream().noneMatch(AbstractWidget::isHighlighted)
				&& game.getLastInputType() == InputType.NONE, "nothing on " + game.gui.screen() + " lights up by itself"));
	}

	private List<Boolean> ownSwitches() {
		ClientSettings own = PotentClient.settings();
		return List.of(own.mainMenu, own.settingsMenu, own.behindMenus == ClientSettings.Behind.VIDEO, own.animations);
	}

	private boolean isExplaining() {
		return ((Motion) Hidden.get(Hint.class, null, "shown")).value() > 0.5f;
	}

	private void newKeyWorks() {
		this.context.waitFor(game -> game.player.onGround(), 100);
		this.context.getInput().holdKey(InputConstants.KEY_K);
		this.context.waitFor(game -> !game.player.onGround(), 20);
		this.context.getInput().releaseKey(InputConstants.KEY_K);
		this.context.waitFor(game -> game.player.onGround(), 100);
	}
}
