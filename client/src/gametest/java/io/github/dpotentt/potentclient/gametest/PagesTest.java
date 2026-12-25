package io.github.dpotentt.potentclient.gametest;

import static io.github.dpotentt.potentclient.gametest.Steps.check;

import com.google.common.collect.ImmutableMap;
import com.mojang.blaze3d.platform.InputConstants;
import io.github.dpotentt.potentclient.PotentClient;
import io.github.dpotentt.potentclient.game.GameDetails;
import io.github.dpotentt.potentclient.link.LauncherLink;
import io.github.dpotentt.potentclient.ui.hub.Hub;
import io.github.dpotentt.potentclient.ui.menu.MainMenu;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.ObjectSelectionList;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.options.LanguageSelectScreen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.client.gui.screens.options.UnsupportedGraphicsWarningScreen;
import net.minecraft.client.gui.screens.options.VideoSettingsScreen;
import net.minecraft.client.gui.screens.packs.PackSelectionScreen;
import net.minecraft.network.chat.Component;

/** The pages that do more than change settings: mods, versions, languages, resource packs, and what opens on top of them. */
public final class PagesTest extends GameTest {
	private static final int[] SIZE = {1280, 720, 3};

	@Override
	protected void run() {
		this.steps.size(SIZE);
		this.mods();
		this.sections();
		this.otherScreens();
		this.speaksGerman();
		this.asksAboutTheGraphicsCard();
		this.copiesDetails();
		this.explainsEveryState();
	}

	private void mods() {
		this.openPage("potent-client.page.installed");
		for (String name : List.of("Potent Client", "Minecraft", "Fabric Loader")) {
			check(this.steps.hasRow(name), "the mods have " + name + " among them");
		}
		check(!this.steps.hasRow("ID"), "no mod is open at first");
		this.steps.clickRow("Fabric Loader");
		check(this.steps.value("ID").equals("fabricloader"), "a click opens a mod");
		check(this.steps.value("Licence").equals("Apache-2.0"), "its licence is there: " + this.steps.value("Licence"));

		this.steps.clickRow("Website");
		this.context.waitForScreen(ConfirmLinkScreen.class);
		this.steps.click("gui.no");
		this.context.waitForScreen(Hub.class);
		check(this.steps.hasRow("ID"), "the mod is still open after the question about the link");
		this.steps.click("gui.back");
		check(!this.steps.hasRow("ID") && this.steps.hasRow("Fabric Loader"), "the arrow goes back to the cards");

		this.steps.tabTo("Minecraft");
		this.steps.key(InputConstants.KEY_RETURN);
		check(this.steps.value("ID").equals("minecraft"), "Enter opens a mod as well");
		this.steps.key(InputConstants.KEY_ESCAPE);
		String at = this.context.computeOnClient(game -> Steps.list(game).getFocused() instanceof AbstractWidget card ? card.getMessage().getString() : "");
		check(at.equals("Minecraft"), "Escape goes back to the card, not to " + at);

		// Cards are found by what is written about them.
		this.steps.search("fabricloader");
		check(this.steps.hasRow("Fabric Loader") && !this.steps.hasRow("Potent Client"), "the search finds a mod by its id");
		this.steps.clickRow("Fabric Loader");
		check(this.steps.hasRow("ID"), "what was found can be opened");
		this.steps.key(InputConstants.KEY_ESCAPE);
		check(this.steps.hasRow("Fabric Loader") && !this.steps.hasRow("Minecraft"), "then the search is still there");
		this.steps.key(InputConstants.KEY_ESCAPE);
		check(this.isOpen(Hub.class) && this.steps.hasRow("Minecraft"), "and after that the page");
		this.done();
	}

	/** Each of the buttons at the top remembers its own page. */
	private void sections() {
		this.openPage("options.sounds");
		this.steps.goTo("potent-client.page.installed");
		check(!this.steps.has("options.sounds"), "the pages on the left belong to the button at the top");
		this.steps.click("options.title");
		check(this.steps.hasRow("Master Volume"), "the settings are where they were left");
		this.steps.click("potent-client.page.mods");
		check(this.steps.hasRow("Open the mods folder"), "the mods as well");
		this.done();
	}

	private void otherScreens() {
		this.openPage("potent-client.page.more");
		this.steps.clickRow("Resource Packs");
		this.context.waitForScreen(PackSelectionScreen.class);
		this.steps.escapeTo(Hub.class);
		// The game may load everything again now.
		this.context.waitFor(game -> game.gui.overlay() == null, 20 * 60);

		// The game's own settings are still there, with their own pages.
		this.steps.clickRow("Minecraft's own settings screen");
		this.context.waitForScreen(OptionsScreen.class);
		this.steps.click("options.video");
		this.context.waitForScreen(VideoSettingsScreen.class);
		this.steps.escapeTo(OptionsScreen.class);
		this.steps.escapeTo(Hub.class);
		this.steps.escapeTo(MainMenu.class);
	}

	/** The game loads everything again for that. */
	private void choose(String search, String language) {
		this.openPage("potent-client.page.more");
		this.steps.clickRow(Steps.name(Component.translatable("options.language")));
		this.context.waitForScreen(LanguageSelectScreen.class);
		this.context.getInput().typeChars(search);
		this.context.waitTick();
		double[] at = this.context.computeOnClient(game -> game.gui.screen().children().stream()
				.filter(ObjectSelectionList.class::isInstance).flatMap(list -> ((ObjectSelectionList<?>) list).children().stream())
				.filter(entry -> entry.getNarration().getString().contains(language))
				.map(entry -> new double[] {entry.getX() + entry.getWidth() / 2.0, entry.getY() + entry.getHeight() / 2.0})
				.findFirst().orElseThrow(() -> new AssertionError(language + " is one of the languages")));
		this.steps.pointAt(at[0], at[1]);
		this.context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
		this.context.waitTick();
		this.steps.click("gui.done");
		this.context.waitFor(game -> game.gui.overlay() == null && game.gui.screen() instanceof Hub, 20 * 60);
		this.context.waitTicks(5);
	}

	private void speaksGerman() {
		this.choose("Deutsch", "Deutsch (Deutschland)");
		check(this.context.computeOnClient(game -> Steps.list(game).rows().stream().anyMatch(row -> row.getMessage().getString().equals("Sprache"))),
				"the page that is open speaks German at once");
		this.steps.click("options.video");
		check(this.steps.hasRow("Sichtfeld") && !this.steps.hasRow("FOV"), "the settings speak German at once");
		// German words are long.
		for (int[] size : new int[][] {{320, 240, 1}, {854, 480, 2}, SIZE}) {
			this.steps.size(size);
			for (Hub.Place place : Hub.Place.values()) {
				this.context.setScreen(() -> new Hub(null, place));
				this.context.waitTicks(2);
				this.context.runOnClient(game -> Layout.inspect(game, "in German, " + place));
			}
			this.context.setScreen(() -> new Hub(null, Hub.Place.VIDEO));
			this.context.waitTicks(10);
			this.steps.screenshot("german-video", size);
			this.context.setScreen(MainMenu::new);
			this.context.waitTicks(10);
			this.context.runOnClient(game -> Layout.inspect(game, "in German, the main menu"));
			this.steps.screenshot("german-main", size);
		}
		this.choose("English", "English (US)");
		this.steps.click("options.video");
		check(this.steps.hasRow("FOV"), "the settings speak English again");
		this.done();
	}

	/** Changes something that otherwise only the class itself can change. @param of has the field, or its class if that is static */
	private static void put(Object of, String name, Object value) {
		try {
			Hidden.field(of instanceof Class<?> type ? type : of.getClass(), name).set(of, value);
		} catch (ReflectiveOperationException e) {
			throw new AssertionError(e);
		}
	}

	/** Pretends that the graphics card is on the game's list of those with problems, and that a mod wants to ask about it. */
	private void asksAboutTheGraphicsCard() {
		this.context.runOnClient(game -> {
			game.options.improvedTransparency().set(false);
			put(game.getGpuWarnlistManager(), "warnings", ImmutableMap.of("renderer", "a card for this test"));
		});
		this.openPage("options.video");
		this.context.runOnClient(game -> game.getGpuWarnlistManager().showWarning());
		this.steps.clickRow("Improved Transparency");
		this.context.waitForScreen(UnsupportedGraphicsWarningScreen.class);
		this.steps.click("options.graphics.warning.cancel");
		this.context.waitForScreen(Hub.class);
		check(!this.context.computeOnClient(game -> game.options.improvedTransparency().get()), "saying no leaves it off");

		this.context.runOnClient(game -> {
			game.getGpuWarnlistManager().resetWarnings();
			game.getGpuWarnlistManager().showWarning();
		});
		this.steps.clickRow("Improved Transparency");
		this.context.waitForScreen(UnsupportedGraphicsWarningScreen.class);
		this.steps.click("options.graphics.warning.accept");
		this.context.waitForScreen(Hub.class);
		check(this.context.computeOnClient(game -> game.options.improvedTransparency().get()), "saying yes turns it on");
		this.context.runOnClient(game -> {
			put(game.getGpuWarnlistManager(), "warnings", ImmutableMap.of());
			game.getGpuWarnlistManager().resetWarnings();
		});
		this.done();
	}

	private void copiesDetails() {
		this.openPage("potent-client.name");
		this.steps.clickRow("Copy details");
		check(this.steps.hasRow("Copied"), "it says that it has worked");
		String copied = this.context.computeOnClient(game -> game.keyboardHandler.getClipboard());
		GameDetails details = this.context.computeOnClient(game -> GameDetails.read());
		check(copied.contains("Potent Client " + details.mod() + " (launcher "), "the versions are copied: " + copied);
		check(copied.contains(details.device()), "the graphics card is copied: " + copied);
		check(!copied.contains(System.getProperty("user.name")) && !copied.contains(System.getProperty("user.home")),
				"nothing private is copied: " + copied);
		this.context.waitTicks(45);
		check(this.steps.hasRow("Copy details"), "after a moment it can be used again");
		this.done();
	}

	/** What a player sees when the launcher and the mod don't fit, or without the launcher. */
	private void explainsEveryState() {
		Path folder = Path.of("links");
		try {
			Files.createDirectories(folder);
			String good = Files.readString(Path.of(System.getProperty(LauncherLink.PROPERTY)));
			Files.writeString(folder.resolve("other.json"), good.replaceAll("\"mod_version\": \"[^\"]*\"", "\"mod_version\": \"9.9.9+26.4.1\""));
			Files.writeString(folder.resolve("future.json"), good.replace("\"format\": 1", "\"format\": 7"));
		} catch (IOException e) {
			throw new AssertionError(e);
		}
		String version = GameDetails.modVersion(PotentClient.ID);
		LauncherLink real = PotentClient.link();
		this.state(LauncherLink.open(null, version), LauncherLink.State.ALONE, "Started without the Potent Client launcher.");
		this.state(LauncherLink.open(folder.resolve("other.json").toString(), version), LauncherLink.State.OTHER_VERSION,
				"The launcher brought client mod 9.9.9+26.4.1, but " + version + " is running.");
		this.state(LauncherLink.open(folder.resolve("future.json").toString(), version), LauncherLink.State.UNREADABLE,
				"The launcher and this client mod are from releases that don't fit together.");
		this.state(real, LauncherLink.State.MATCHED, "The launcher and the client mod match.");
	}

	private void state(LauncherLink link, LauncherLink.State state, String text) {
		check(link.state() == state, "the launcher's file means " + state);
		this.context.runOnClient(game -> put(PotentClient.class, "launcher", link));
		for (int[] size : new int[][] {{320, 240, 1}, SIZE}) {
			this.steps.size(size);
			this.context.setScreen(MainMenu::new);
			this.context.waitTicks(10);
			this.steps.screenshot("state-main-" + state.name().toLowerCase(Locale.ROOT), size);
			this.openPage("potent-client.name");
			this.context.runOnClient(game -> {
				Layout.inspect(game, state.name());
				check(Steps.list(game).rows().stream().anyMatch(row -> row.getMessage().getString().startsWith(text)), "it says: " + text);
			});
			this.context.waitTicks(10);
			this.steps.screenshot("state-page-" + state.name().toLowerCase(Locale.ROOT), size);
			this.done();
		}
	}
}
