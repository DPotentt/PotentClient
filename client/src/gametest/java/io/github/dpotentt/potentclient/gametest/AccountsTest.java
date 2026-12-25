package io.github.dpotentt.potentclient.gametest;

import static io.github.dpotentt.potentclient.gametest.PretendServices.ALEX;
import static io.github.dpotentt.potentclient.gametest.PretendServices.SAM;
import static io.github.dpotentt.potentclient.gametest.Steps.check;

import com.mojang.authlib.minecraft.report.AbuseReportLimits;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.util.UndashedUuid;
import io.github.dpotentt.potentclient.gametest.PretendServices.Person;
import io.github.dpotentt.potentclient.link.LauncherLink;
import io.github.dpotentt.potentclient.ui.menu.MainMenu;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.reporting.DiscardReportWarningScreen;
import net.minecraft.client.gui.screens.reporting.SkinReportScreen;
import net.minecraft.client.multiplayer.chat.report.SkinReport;
import net.minecraft.client.resources.DefaultPlayerSkin;

/**
 * Switches between two accounts that don't exist, with a launcher and services that only pretend. The game says that it
 * isn't the demo meanwhile, but nothing is played. This is the last test, because the services are gone afterwards.
 */
public final class AccountsTest extends GameTest {
	private static final int TEN_SECONDS = 200;
	private static final int[] SIZE = {1280, 720, 3};

	private final Path launch = Path.of(System.getProperty(LauncherLink.PROPERTY));
	private PretendServices services;

	@Override
	protected void run() {
		this.steps.size(SIZE);
		this.inTheDemo();
		try (PretendServices services = new PretendServices()) {
			this.services = services;
			String before = Files.readString(this.launch);
			services.replaceMojang();
			this.context.runOnClient(game -> Hidden.set(Minecraft.class, game, "demo", false));
			this.context.setScreen(MainMenu::new);
			try {
				this.withoutTheLauncher(before);
				this.write(before.replaceFirst("\"accounts\": \\{[^}]*}", services.address()));
				this.switches();
				this.toOneWhoMayNotPlayOnServers();
				this.signsIn();
				this.launcherHasAProblem();
				this.unsentReport();
				this.keyboard();
				this.launcherCloses();
			} finally {
				this.context.runOnClient(game -> Hidden.set(Minecraft.class, game, "demo", true));
				this.write(before);
			}
		} catch (IOException e) {
			throw new AssertionError(e);
		}
		this.context.setScreen(MainMenu::new);
		this.context.waitTick();
	}

	private void inTheDemo() {
		this.open("Player");
		this.says("This is Minecraft's demo");
		// Nothing below the list reacts.
		String screen = this.context.computeOnClient(game -> game.gui.screen().getClass().getSimpleName());
		this.steps.pointAt(30, 60);
		this.context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
		this.context.waitTick();
		check(this.isListOpen(), "a click on the list doesn't close it");
		// A click next to it only closes it, even on a button.
		this.steps.click("menu.playdemo");
		check(!this.isListOpen() && this.isOpen(MainMenu.class), "a click next to the list only closes it, on the " + screen);
	}

	private void withoutTheLauncher(String launchFile) throws IOException {
		this.write(launchFile.replaceFirst(",\\s*\"accounts\": \\{[^}]*}", ""));
		this.context.waitTicks(30);
		this.open("Player");
		this.waitUntilItSays("start the game with the Potent Client launcher");
		this.steps.click("Playing as Player");
		check(!this.isListOpen(), "the button closes the list as well");
	}

	private void switches() {
		// The mod looks at the launcher's file once a second.
		this.context.waitTicks(30);
		this.services.mayAnswer = new CountDownLatch(1);
		this.open("Player");
		this.context.waitFor(game -> this.rows(game).contains(ALEX.name()) && this.rows(game).contains(SAM.name()), TEN_SECONDS);
		this.context.waitTicks(10);
		this.steps.screenshot("accounts", SIZE);
		this.steps.clickRow(ALEX.name());
		check(!this.context.computeOnClient(game -> Steps.row(game, SAM.name()).isActive()), "one after the other");
		this.context.waitTicks(10);
		this.steps.screenshot("accounts-switching", SIZE);
		check(this.context.computeOnClient(game -> game.getUser().getName()).equals("Player"), "it takes until the launcher answers");
		this.services.mayAnswer.countDown();
		this.plays(ALEX);
		check(this.services.launcherWasAsked.equals(List.of("switch " + ALEX.id())), "asked: " + this.services.launcherWasAsked);
		check(!this.isListOpen(), "the list closes when it is done");
		this.context.runOnClient(game -> {
			check(Steps.find(game, "menu.multiplayer").isActive(), "Alex may play on servers");
			check(Steps.find(game, "Realms").isActive(), "Alex may play in Realms");
		});
		this.asked("getFriends", ALEX);
		this.steps.screenshot("accounts-alex", SIZE);
	}

	private void toOneWhoMayNotPlayOnServers() {
		this.open(ALEX.name());
		this.context.waitFor(game -> this.rows(game).equals(List.of("Playing as " + ALEX.name(), SAM.name(), "Add an account")), TEN_SECONDS);
		this.steps.clickRow(SAM.name());
		this.plays(SAM);
		this.context.runOnClient(game -> {
			AbstractWidget servers = Steps.find(game, "menu.multiplayer");
			check(!servers.isActive(), "Sam may not play on servers");
			check(!Steps.find(game, "Realms").isActive(), "Sam may not play in Realms");
		});
		this.asked("getFriends", SAM);
		// Sam has a friend request, which the game's own button knows once a second or so.
		this.context.waitTicks(60);
		this.steps.screenshot("accounts-sam", SIZE);
	}

	private void signsIn() {
		this.services.launcherWasAsked.clear();
		this.services.signedOut = ALEX;
		this.open(SAM.name());
		this.steps.clickRow("Add an account");
		this.waitUntilItSays("Sign in in your browser");
		check(this.services.launcherWasAsked.equals(List.of("sign_in")), "asked: " + this.services.launcherWasAsked);
		this.context.waitTicks(10);
		this.steps.screenshot("accounts-adding", SIZE);
		this.steps.clickRow(ALEX.name());
		this.context.waitFor(game -> this.services.launcherWasAsked.size() == 2, TEN_SECONDS);
		check(this.services.launcherWasAsked.getLast().equals("sign_in"), "signing in again: " + this.services.launcherWasAsked);
		this.services.signedOut = null;
		// The list looks again by itself.
		this.context.waitTicks(80);
		this.steps.key(InputConstants.KEY_ESCAPE);
		check(!this.isListOpen() && this.isOpen(MainMenu.class), "Escape closes the list");
		this.open(SAM.name());
		check(!this.words().contains("browser"), "what was said is forgotten: " + this.words());
	}

	private void launcherHasAProblem() {
		this.services.problem = "Microsoft asks you to sign in again.";
		this.services.mayAnswer = new CountDownLatch(1);
		this.steps.clickRow(ALEX.name());
		// It is told even if nobody looks at the list any more.
		this.steps.key(InputConstants.KEY_ESCAPE);
		check(!this.isListOpen(), "the list can be closed meanwhile");
		this.services.mayAnswer.countDown();
		this.context.waitFor(game -> this.isListOpen(game), TEN_SECONDS);
		this.waitUntilItSays(this.services.problem);
		this.plays(SAM);
		this.context.waitTicks(10);
		this.steps.screenshot("accounts-problem", SIZE);
		this.services.problem = null;
	}

	private void rememberReport() {
		this.context.runOnClient(game -> game.getReportingContext().setReportDraft(new SkinReport.Builder(
				UndashedUuid.fromStringLenient(ALEX.id()), DefaultPlayerSkin::getDefaultSkin, AbuseReportLimits.DEFAULTS).report()));
	}

	/** Nobody else can send it, so the player decides what happens to it. */
	private void unsentReport() {
		this.rememberReport();
		this.steps.clickRow(ALEX.name());
		this.context.waitForScreen(DiscardReportWarningScreen.class);
		this.context.waitTick();
		this.context.runOnClient(game -> Layout.inspect(game, "the question about the report"));
		this.steps.screenshot("accounts-report", SIZE);
		this.steps.click("gui.abuseReport.draft.edit");
		this.context.waitForScreen(SkinReportScreen.class);
		//? if <=26.3
		//- // Older versions forget it when it's opened again.
		//- this.rememberReport();
		//? end
		this.context.setScreen(MainMenu::new);
		this.context.waitTick();
		this.open(SAM.name());
		this.context.waitTicks(20);
		this.steps.clickRow(ALEX.name());
		this.context.waitForScreen(DiscardReportWarningScreen.class);
		this.steps.click("potent-client.accounts.report.discard");
		this.context.waitForScreen(MainMenu.class);
		this.plays(ALEX);
		check(!this.context.computeOnClient(game -> game.getReportingContext().hasDraftReport()), "the report is gone");
	}

	private void keyboard() {
		this.steps.tabTo("Playing as " + ALEX.name());
		this.steps.key(InputConstants.KEY_RETURN);
		check(this.isListOpen(), "the list opens with the keyboard");
		this.context.waitTicks(20);
		this.steps.tabTo(SAM.name());
		this.steps.key(InputConstants.KEY_RETURN);
		this.plays(SAM);
	}

	private void launcherCloses() throws IOException {
		this.open(SAM.name());
		this.context.waitFor(game -> this.rows(game).contains(ALEX.name()), TEN_SECONDS);
		this.services.closeLauncher();
		this.waitUntilItSays("The Potent Client launcher is closed");
		check(!this.context.computeOnClient(this::rows).contains(ALEX.name()), "nobody else can be chosen then");
		this.steps.key(InputConstants.KEY_ESCAPE);
	}

	private void open(String player) {
		this.steps.click("Playing as " + player);
		check(this.isListOpen(), "the list is open");
	}

	private boolean isListOpen() {
		return this.context.computeOnClient(this::isListOpen);
	}

	private boolean isListOpen(Minecraft game) {
		return game.gui.screen() instanceof MainMenu && Hidden.get(MainMenu.class, game.gui.screen(), "list") != null;
	}

	private List<String> rows(Minecraft game) {
		return this.isListOpen(game) ? Steps.list(game).rows().stream().map(row -> row.getMessage().getString()).toList() : List.of();
	}

	private String words() {
		return this.context.computeOnClient(game -> String.join(" | ", this.rows(game)));
	}

	private void says(String text) {
		check(this.words().contains(text), "the list says \"" + text + "\": " + this.words());
	}

	private void waitUntilItSays(String text) {
		this.context.waitFor(game -> String.join(" | ", this.rows(game)).contains(text), TEN_SECONDS);
	}

	private void plays(Person person) {
		this.context.waitFor(game -> game.getUser().getName().equals(person.name()), TEN_SECONDS);
		this.context.waitTicks(3);
		this.context.runOnClient(game -> {
			User user = game.getUser();
			check(user.getProfileId().equals(UndashedUuid.fromStringLenient(person.id())), "the id is the one of " + person.name());
			check(user.getAccessToken().equals(person.token()), "the token is the one of " + person.name());
			check(game.allowsMultiplayer() == person.servers(), "the game knows what " + person.name() + " may do");
			Steps.find(game, "Playing as " + person.name());
		});
		this.asked("getAttributes", person);
	}

	private void asked(String question, Person person) {
		String line = question + " " + person.token();
		this.context.waitFor(game -> this.services.mojangWasAsked.contains(line), TEN_SECONDS);
	}

	/** In one step, as the launcher does it. */
	private void write(String text) throws IOException {
		Path unfinished = this.launch.resolveSibling("launch.json.part");
		Files.writeString(unfinished, text);
		Files.move(unfinished, this.launch, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
	}
}
