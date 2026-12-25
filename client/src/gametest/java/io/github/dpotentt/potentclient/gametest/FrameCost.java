//? file >=26.2
package io.github.dpotentt.potentclient.gametest;

import io.github.dpotentt.potentclient.settings.ClientSettings;
import static io.github.dpotentt.potentclient.gametest.Steps.check;

import com.mojang.blaze3d.systems.TimerQuery;
import io.github.dpotentt.potentclient.PotentClient;
import io.github.dpotentt.potentclient.hud.PotentHud;
import io.github.dpotentt.potentclient.ui.MenuButton;
import io.github.dpotentt.potentclient.ui.OwnScreens;
import io.github.dpotentt.potentclient.ui.editor.HudEditor;
import io.github.dpotentt.potentclient.ui.hub.Hub;
import io.github.dpotentt.potentclient.ui.menu.MainMenu;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.debug.DebugScreenEntries;
import net.minecraft.client.gui.components.debug.DebugScreenEntryStatus;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.options.VideoSettingsScreen;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import org.jspecify.annotations.Nullable;

/**
 * Measures what the menus cost for every frame, next to the game's own ones. It is no test, and only runs when it is
 * asked for: {@code ./gradlew runClientGameTest -Ptests=FrameCost}. Nothing else should be busy at the same time.
 */
public final class FrameCost extends GameTest {
	/** The first round only makes Java and the graphics driver warm. */
	private static final int ROUNDS = 4;
	private static final int FRAMES = 100;

	/** Something to look at, and what every frame of it took in nanoseconds. */
	private static final class Case {
		private final String name;
		private final Function<Minecraft, @Nullable Screen> screen;
		private final List<Long> processor = new ArrayList<>();
		private final List<Long> menu = new ArrayList<>();
		private final List<Long> card = new ArrayList<>();

		private Case(String name, Function<Minecraft, @Nullable Screen> screen) {
			this.name = name;
			this.screen = screen;
		}
	}

	@Override
	protected boolean isSpecial() {
		return true;
	}

	@Override
	protected void run() {
		this.steps.size(new int[] {1920, 1080, 4});
		this.context.runOnClient(game -> {
			game.options.enableVsync().set(false);
			game.options.framerateLimit().set(260);
			// The game measures its graphics card only for this line of the debug screen.
			game.debugEntries.setStatus(DebugScreenEntries.GPU_UTILIZATION, DebugScreenEntryStatus.ALWAYS_ON);
		});
		this.context.waitTicks(5);

		this.measure("In the main menu", List.of(
				new Case("Minecraft's title screen", game -> new TitleScreen()),
				new Case("Potent Client's main menu", game -> new MainMenu()),
				new Case("the same without the video", game -> withoutVideo(new MainMenu())),
				new Case("Minecraft's video settings", game -> new VideoSettingsScreen(new MainMenu(), game, game.options)),
				new Case("Potent Client's video settings", game -> new Hub(new MainMenu(), Hub.Place.VIDEO))));

		this.context.setScreen(MainMenu::new);
		this.context.waitTick();
		this.enterWorld();
		this.context.waitTicks(100);
		this.measure("In a world", List.of(
				new Case("no menu", game -> null),
				new Case("Minecraft's pause menu", game -> new PauseScreen(true)),
				new Case("Minecraft's video settings", game -> new VideoSettingsScreen(new PauseScreen(true), game, game.options)),
				new Case("Potent Client's video settings", game -> new Hub(new PauseScreen(true), Hub.Place.VIDEO)),
				new Case("Potent Client's HUD editor", game -> new HudEditor(null))));
		this.context.runOnClient(FrameCost::measureEmptyHud);
		this.context.setScreen(() -> null);
		this.context.waitTick();
		this.leaveWorld();
	}

	private static Screen withoutVideo(Screen screen) {
		PotentClient.settings().behindMenus = ClientSettings.Behind.PLAIN;
		return screen;
	}

	private void measure(String where, List<Case> cases) {
		for (int round = 0; round < ROUNDS; round++) {
			for (Case one : cases) {
				boolean counts = round > 0;
				this.context.runOnClient(game -> {
					PotentClient.settings().behindMenus = ClientSettings.Behind.VIDEO;
					Screen screen = one.screen.apply(game);
					if (screen == null) {
						game.gui.setScreen(null);
					} else {
						OwnScreens.openOriginal(screen);
						// Our button in the corner isn't part of the game's own screens.
						Layout.widgets(screen).stream().filter(MenuButton.class::isInstance).forEach(button -> button.setVisible(false));
					}
				});
				// Until everything has slid into its place.
				this.context.waitTicks(12);
				this.context.runOnClient(game -> frames(game, one, counts));
			}
		}
		StringBuilder text = new StringBuilder("\n" + where + ", 1920x1080, GUI scale 4, medians in ms (slowest hundredth)\n");
		text.append(String.format(Locale.ROOT, "%-34s %18s %18s %18s%n", "", "processor", "of that, menu", "graphics card"));
		for (Case one : cases) {
			text.append(String.format(Locale.ROOT, "%-34s %18s %18s %18s%n", one.name, read(one.processor), read(one.menu), read(one.card)));
		}
		System.out.println(text);
	}

	private static void frames(Minecraft game, Case into, boolean counts) {
		TimerQuery card = (TimerQuery) Hidden.get(Minecraft.class, game, "timerQuery");
		boolean inWorld = game.level != null;
		for (int i = 0; i < FRAMES; i++) {
			long start = System.nanoTime();
			game.gui.extractRenderState(game.getDeltaTracker(), inWorld, true);
			long menu = System.nanoTime() - start;
			game.renderFrame(true);
			if (counts) {
				into.menu.add(menu);
				into.processor.add(game.getFrameTimeNs());
				into.card.add(card.get());
			}
		}
	}

	private static String read(List<Long> times) {
		List<Long> sorted = times.stream().sorted().toList();
		return String.format(Locale.ROOT, "%.3f (%.3f)", sorted.get(sorted.size() / 2) / 1e6, sorted.get(sorted.size() * 99 / 100) / 1e6);
	}

	/** What everyone pays for the HUD while playing, as long as there are no elements. */
	private static void measureEmptyHud(Minecraft game) {
		TestElement.removeOthers();
		GuiGraphicsExtractor graphics = new GuiGraphicsExtractor(game, new GuiRenderState(), 0, 0);
		int times = 50_000_000;
		for (int round = 0; round < 3; round++) {
			long start = System.nanoTime();
			for (int i = 0; i < times; i++) {
				PotentHud.draw(graphics);
			}
			System.out.printf(Locale.ROOT, "The empty HUD: %.2f ns for a frame%n", (System.nanoTime() - start) / (double) times);
		}
	}
}
