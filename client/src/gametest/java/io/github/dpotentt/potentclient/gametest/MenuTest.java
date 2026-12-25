package io.github.dpotentt.potentclient.gametest;

import static io.github.dpotentt.potentclient.gametest.Steps.check;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.dpotentt.potentclient.ui.editor.HudEditor;
import io.github.dpotentt.potentclient.ui.hub.Hub;
import io.github.dpotentt.potentclient.ui.menu.MainMenu;
import io.github.dpotentt.potentclient.ui.menu.Wallpaper;
import io.github.dpotentt.potentclient.ui.widget.Control;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MusicToastDisplayState;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.CreditsAndAttributionScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.WorldOptionsScreen;
import net.minecraft.client.gui.screens.achievement.StatsScreen;
import net.minecraft.client.gui.screens.advancements.AdvancementsScreen;
import net.minecraft.client.gui.screens.multiplayer.SafetyScreen;
import net.minecraft.client.gui.screens.options.LanguageSelectScreen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundSource;
import org.jspecify.annotations.Nullable;

/** Where the lines of both menus lead, and what players get who keep the game's own menus. */
public final class MenuTest extends GameTest {
	private static final String OWN_BUTTON = "potent-client.name";
	private static final int[] SIZE = {1280, 720, 3};
	private static final List<int[]> SIZES = List.of(
			new int[] {320, 240, 1}, new int[] {854, 480, 2}, SIZE, new int[] {1920, 1080, 1}, new int[] {1920, 1080, 4});

	@Override
	protected void run() {
		this.steps.size(SIZE);
		this.memoryForTheWorld();
		this.videoPlays();
		this.mainMenu();
		this.mainMenuWithTheKeyboard();
		this.mainMenuOfTheFullGame();
		this.buttonsOfAnotherMod("menu.resetdemo", null);
		this.context.setScreen(MainMenu::new);
		this.context.waitTick();
		this.withTheGamesOwnTitleScreen();
		this.enterWorld();
		this.videoRests();
		this.coresOfOtherThreads();
		this.pauseMenu();
		this.buttonInThePauseMenu();
		this.withTheGamesOwnSettings();
		this.leavesTheWorld();
	}

	private void videoPlays() {
		this.context.waitFor(game -> videoThread() != null && shownUntil() != 0, 200);
		long start = System.nanoTime();
		long from = shownUntil();
		ThreadMXBean threads = ManagementFactory.getThreadMXBean();
		long busy = threads.getThreadCpuTime(videoThread().threadId());
		this.context.waitFor(game -> System.nanoTime() - start > 3_000_000_000L, 400);
		double seconds = (System.nanoTime() - start) / 1e9;
		double shown = (shownUntil() - from) / 1e9;
		busy = threads.getThreadCpuTime(videoThread().threadId()) - busy;
		System.out.printf(Locale.ROOT, "The video has played %.2f s in %.2f s and kept one processor busy for %.1f %% of the time%n",
				shown, seconds, busy / seconds / 1e7);
		check(Math.abs(shown - seconds) < 0.5, "the video plays as fast as it should: " + shown + " s in " + seconds + " s");
	}

	/** Whoever plays doesn't pay for it. */
	private void videoRests() {
		this.context.waitFor(game -> videoThread() == null, 400);
	}

	private static @Nullable Thread videoThread() {
		return Thread.getAllStackTraces().keySet().stream().filter(thread -> thread.getName().equals("Potent Client wallpaper")).findAny().orElse(null);
	}

	private static long shownUntil() {
		Object video = Hidden.get(Wallpaper.class, null, "only");
		return video == null ? 0 : (long) Hidden.get(Wallpaper.class, video, "nextAt");
	}

	/** If there was less of it than threads that build the world, parts of the world would never appear. See Cores. */
	private void memoryForTheWorld() {
		this.runsEverywhere("Test thread");
		int free = this.context.computeOnClient(game -> game.gameRenderer.renderBuffers().sectionBufferPool().getFreeBufferCount());
		int processors = Runtime.getRuntime().availableProcessors();
		check(free == processors, "there is memory for building the world on all " + processors + " processors, not only on " + free);
	}

	/** The world's own thread is started by the one that draws, and may still run everywhere. */
	private void coresOfOtherThreads() {
		this.runsEverywhere("Server thread");
	}

	/** Compares it with the first thread of the program. */
	private void runsEverywhere(String thread) {
		if (Files.exists(Path.of("/proc/self/task"))) {
			this.context.waitFor(game -> cores(thread).equals(cores("java")));
		}
	}

	private static String cores(String name) {
		try (Stream<Path> threads = Files.list(Path.of("/proc/self/task"))) {
			for (Path thread : threads.toList()) {
				if (Files.readString(thread.resolve("comm")).strip().equals(name)) {
					return Files.readAllLines(thread.resolve("status")).stream().filter(line -> line.startsWith("Cpus_allowed_list")).findAny().orElseThrow();
				}
			}
			return "no " + name;
		} catch (IOException e) {
			return e.toString();
		}
	}

	private Class<?> screen() {
		return this.context.computeOnClient(game -> game.gui.screen() == null ? null : game.gui.screen().getClass());
	}

	/** Clicks something, looks at what opens, and goes back with Escape. */
	private void leadsTo(String key, Class<? extends Screen> there, Class<? extends Screen> back) {
		this.steps.click(key);
		this.context.waitForScreen(there);
		this.steps.escapeTo(back);
	}

	private void leadsToPage(String key, String page, Class<? extends Screen> back) {
		this.steps.click(key);
		this.context.waitForScreen(Hub.class);
		this.isAt(page);
		this.steps.click("gui.done");
		this.context.waitForScreen(back);
	}

	private void isAt(String page) {
		String narration = this.context.computeOnClient(Steps::narration);
		check(narration.contains(page), "the settings show the page " + page + ": " + narration);
	}

	private void mainMenu() {
		check(this.screen() == MainMenu.class, "the game starts with the main menu, not with " + this.screen());
		this.leadsToPage("potent-client.page.mods", "Mods", MainMenu.class);
		this.leadsTo("menu.options", Hub.class, MainMenu.class);
		this.leadsTo("options.language", LanguageSelectScreen.class, MainMenu.class);
		this.leadsToPage("options.accessibility", "Accessibility Settings", MainMenu.class);
		this.leadsTo("title.credits", CreditsAndAttributionScreen.class, MainMenu.class);
		String version = this.context.computeOnClient(game -> Layout.widgets(game.gui.screen()).stream()
				.map(widget -> widget.getMessage().getString()).filter(text -> text.startsWith("Potent Client 0.")).findFirst().orElse(""));
		check(version.contains("Minecraft " + SharedConstants.getCurrentVersion().name() + " Demo") && version.contains("Modded"), "the versions are at the edge: " + version);
		this.leadsToPage(version, "Potent Client", MainMenu.class);
		check(this.context.computeOnClient(game -> Steps.find(game, "menu.quit").isActive()), "the game can be closed");
		check(!this.context.computeOnClient(game -> Steps.find(game, "menu.resetdemo").isActive()), "there is no demo world to reset yet");
	}

	private void mainMenuWithTheKeyboard() {
		// The key that opens the settings also closes them.
		this.steps.key(InputConstants.KEY_RSHIFT);
		this.context.waitForScreen(Hub.class);
		this.steps.key(InputConstants.KEY_RSHIFT);
		this.context.waitForScreen(MainMenu.class);

		// Down to the icons, and then along them.
		String name = "Options";
		this.steps.tabTo("Play Demo World");
		this.steps.key(InputConstants.KEY_DOWN);
		for (int i = 0; i < 5 && !name.equals(this.focused()); i++) {
			boolean isRight = this.context.computeOnClient(game ->
					Steps.find(game, "menu.options").getX() > ((AbstractWidget) game.gui.screen().getFocused()).getX());
			this.steps.key(isRight ? InputConstants.KEY_RIGHT : InputConstants.KEY_LEFT);
		}
		check(name.equals(this.focused()), "the arrow keys go to the icons, not to " + this.focused());
		this.steps.key(InputConstants.KEY_RETURN);
		this.context.waitForScreen(Hub.class);
		this.steps.escapeTo(MainMenu.class);
		//? if >=26.4
		// Older versions forget it with every screen.
		check(name.equals(this.focused()), "the keyboard is still where it was, not at " + this.focused());
		//? end
	}

	private String focused() {
		return this.context.computeOnClient(game ->
				game.gui.screen().getFocused() instanceof AbstractWidget widget ? widget.getMessage().getString() : "nothing");
	}

	private void mainMenuOfTheFullGame() {
		FullMenu.open(this.context);
		this.context.waitTicks(20);
		FullMenu.addNews(this.context);
		this.context.waitTick();
		this.context.runOnClient(game -> {
			List<AbstractWidget> lines = this.usable(game, "menu.singleplayer", "menu.multiplayer", "Realms");
			List<Integer> places = lines.stream().map(AbstractWidget::getY).toList();
			check(places.equals(places.stream().sorted().distinct().toList()), "the large buttons are below each other: " + places);
			check(lines.stream().map(AbstractWidget::getX).distinct().count() == 1, "they begin at the same place");
			List<AbstractWidget> icons = this.usable(game, "potent-client.page.mods", "menu.options", "gui.friends.open",
					"options.language", "options.accessibility");
			check(icons.stream().map(AbstractWidget::getY).distinct().count() == 1, "the icons are next to each other");
			check(icons.getFirst().getY() > lines.getLast().getBottom(), "they are below the large buttons");
			AbstractWidget player = this.usable(game, "Playing as Player").getFirst();
			AbstractWidget quit = this.usable(game, "menu.quit").getFirst();
			check(player.getX() < 20 && player.getY() < 20, "the account is at the top left");
			check(quit.getRight() > game.gui.screen().width - 20 && quit.getY() < 20, "the way out is at the top right");
		});
		this.steps.screenshot("main-full", SIZE);
		FullMenu.removeNews(this.context);

		// Without any worlds, the game goes straight on to making one.
		this.leadsTo("menu.singleplayer", CreateWorldScreen.class, MainMenu.class);
		FullMenu.open(this.context);
		this.context.waitTicks(20);
		this.steps.tabTo("Singleplayer");
		this.steps.key(InputConstants.KEY_RETURN);
		this.context.waitForScreen(CreateWorldScreen.class);
		this.steps.escapeTo(MainMenu.class);
		FullMenu.open(this.context);
		this.context.waitTicks(20);
		// The game's warning about servers, which asks before anything is connected.
		this.steps.click("menu.multiplayer");
		this.context.waitForScreen(SafetyScreen.class);
		this.steps.click("gui.back");
		this.context.waitForScreen(MainMenu.class);
	}

	private List<AbstractWidget> usable(Minecraft game, String... keys) {
		return Stream.of(keys).map(key -> {
			AbstractWidget widget = Steps.find(game, key);
			check(widget.isActive(), key + " can be pressed");
			return widget;
		}).toList();
	}

	/**
	 * Another mod puts two buttons on the menu when it is ready, as Fabric API lets it. The large one becomes one of the
	 * large ones in our look. The small one gets a place among the icons.
	 *
	 * @param before what comes before the large one, if anything special does
	 * @param after  what comes after it
	 */
	private void buttonsOfAnotherMod(String before, String after) {
		int[] pressed = new int[2];
		this.context.runOnClient(game -> {
			for (Button button : List.of(
					Button.builder(Component.literal("Another Mod..."), it -> pressed[0]++).bounds(3, 3, 98, 20).build(),
					Button.builder(Component.literal("AM"), it -> pressed[1]++).bounds(3, 3, 20, 20).build())) {
				Hidden.call(Screen.class, game.gui.screen(), "addRenderableWidget", GuiEventListener.class, button);
			}
		});
		this.context.waitTicks(3);
		this.context.runOnClient(game -> {
			Layout.inspect(game, "a menu with buttons of another mod");
			AbstractWidget line = Steps.find(game, "Another Mod");
			check(line instanceof Control, "the large button is a line in our look, not " + line);
			check(before == null || line.getY() > Steps.find(game, before).getY(), "it is below \"" + before + "\"");
			check(after == null || line.getY() < Steps.find(game, after).getY(), "it is above \"" + after + "\"");
		});
		this.steps.screenshot("another-mod-" + (this.isOpen(MainMenu.class) ? "main" : "pause"), SIZE);
		this.steps.click("Another Mod");
		this.steps.click("AM");
		check(pressed[0] == 1 && pressed[1] == 1, "both were pressed once, not " + pressed[0] + " and " + pressed[1] + " times");
	}

	private void toggle(String name) {
		this.steps.clickRow(name);
		this.steps.click("gui.done");
		this.context.waitTicks(2);
	}

	private void withTheGamesOwnTitleScreen() {
		this.openPage("potent-client.name");
		this.toggle("Potent Client's main menu");
		check(this.screen() == TitleScreen.class, "the game's own title screen is back at once, not " + this.screen());
		// The game lets its title screen fade in.
		this.context.waitTicks(30);
		for (int[] size : SIZES) {
			this.steps.size(size);
			this.steps.nothingOverlaps(OWN_BUTTON);
			this.steps.screenshot("title-original", size);
		}
		this.steps.size(SIZE);
		this.steps.click(OWN_BUTTON);
		this.context.waitForScreen(Hub.class);
		this.toggle("Potent Client's main menu");
		check(this.screen() == MainMenu.class, "our main menu is back at once, not " + this.screen());
	}

	private void pauseMenu() {
		this.steps.key(InputConstants.KEY_ESCAPE);
		this.context.waitForScreen(PauseScreen.class);
		check(this.context.computeOnClient(game -> game.isPaused()), "the world is paused");
		this.leadsTo("gui.advancements", AdvancementsScreen.class, PauseScreen.class);
		this.leadsTo("gui.stats", StatsScreen.class, PauseScreen.class);
		this.leadsTo("menu.options", Hub.class, PauseScreen.class);
		this.leadsTo("options.worldOptions.button", WorldOptionsScreen.class, PauseScreen.class);
		for (String link : new String[] {"menu.reportBugs", "menu.sendFeedback"}) {
			this.steps.click(link);
			this.context.waitForScreen(ConfirmLinkScreen.class);
			this.steps.click("gui.cancel");
			this.context.waitForScreen(PauseScreen.class);
		}
		//? if >=26.2
		check(!this.context.computeOnClient(game -> Steps.find(game, "menu.other_players").isActive()), "nobody else is here");
		//? end
		this.steps.click("menu.returnToGame");
		check(this.screen() == null, "the game goes on");

		// Straight from the game, and back to it.
		this.steps.key(InputConstants.KEY_RSHIFT);
		this.context.waitForScreen(HudEditor.class);
		check(this.context.computeOnClient(game -> game.gui.screen().getNarrationMessage().getString()).contains("HUD editor"), "the key opens the HUD");
		this.steps.key(InputConstants.KEY_ESCAPE);
		check(this.screen() == null, "the game goes on after it");
		this.context.setScreen(() -> new PauseScreen(false));
		this.context.waitTick();
		check(this.screen() == PauseScreen.class, "pausing without a menu stays as it is");
		this.context.setScreen(() -> null);
		this.context.waitTick();
	}

	/** The pause menu is the game's own one, with a button for ours in its corner. */
	private void buttonInThePauseMenu() {
		this.steps.key(InputConstants.KEY_ESCAPE);
		this.context.waitForScreen(PauseScreen.class);
		for (int[] size : SIZES) {
			this.steps.size(size);
			this.steps.nothingOverlaps(OWN_BUTTON);
			this.steps.screenshot("pause", size);
		}
		this.steps.size(SIZE);

		// The title of the music that is playing goes into the same corner.
		this.context.runOnClient(game -> {
			game.options.musicToast().set(MusicToastDisplayState.PAUSE);
			game.options.getSoundSourceOptionInstance(SoundSource.MUSIC).set(0.5);
		});
		this.context.setScreen(() -> new PauseScreen(true));
		this.context.waitTick();
		check(this.context.computeOnClient(game -> Steps.find(game, OWN_BUTTON).getY()) > 30, "the button makes room for the music title");
		this.context.runOnClient(game -> game.options.musicToast().set(MusicToastDisplayState.NEVER));
		this.leadsTo(OWN_BUTTON, Hub.class, PauseScreen.class);
	}

	private void withTheGamesOwnSettings() {
		this.steps.click("menu.options");
		this.context.waitForScreen(Hub.class);
		this.toggle("Potent Client's settings");
		this.context.waitForScreen(PauseScreen.class);
		this.leadsTo("menu.options", OptionsScreen.class, PauseScreen.class);
		// Without the line that leads to ours, there is one just for it.
		this.steps.click(OWN_BUTTON);
		this.context.waitForScreen(Hub.class);
		this.toggle("Potent Client's settings");
		this.context.waitForScreen(PauseScreen.class);
		this.leadsTo("menu.options", Hub.class, PauseScreen.class);
	}

	private void leavesTheWorld() {
		this.steps.leaveWorld();
		this.context.waitTicks(2);
		check(this.screen() == MainMenu.class, "after a world comes the main menu, not " + this.screen());
		check(this.context.computeOnClient(game -> Steps.find(game, "menu.resetdemo").isActive()), "the demo world can be reset now");
	}
}
