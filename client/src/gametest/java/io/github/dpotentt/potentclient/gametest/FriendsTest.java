package io.github.dpotentt.potentclient.gametest;

import static io.github.dpotentt.potentclient.gametest.Steps.check;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.dpotentt.potentclient.OwnKeys;
import io.github.dpotentt.potentclient.PotentClient;
import io.github.dpotentt.potentclient.game.DiscordAccount;
import io.github.dpotentt.potentclient.game.Friends;
import io.github.dpotentt.potentclient.link.FriendList;
import io.github.dpotentt.potentclient.link.LauncherLink;
import io.github.dpotentt.potentclient.ui.friends.FriendCard;
import io.github.dpotentt.potentclient.ui.friends.FriendsScreen;
import io.github.dpotentt.potentclient.ui.hub.Hub;
import io.github.dpotentt.potentclient.ui.menu.MainMenu;
import io.github.dpotentt.potentclient.ui.widget.Row;
import io.github.dpotentt.potentclient.ui.widget.ScrollList;
import io.github.dpotentt.potentclient.ui.widget.TextField;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;

/** Friends and the chat with them, with a launcher that only pretends. */
public final class FriendsTest extends GameTest {
	private static final String SAM = "22222222222242228222222222222222";
	private static final String KIM = "33333333333343338333333333333333";
	private static final String ROBIN = "55555555555545558555555555555555";
	private static final String NOOR = "66666666666646668666666666666666";
	/** The game only looks for a launcher every ten seconds. */
	private static final int LONG = 400;
	private static final int[] SIZE = {1280, 720, 3};
	private static final List<int[]> SIZES = List.of(new int[] {640, 480, 2}, new int[] {854, 480, 1}, new int[] {1920, 1080, 4}, SIZE);

	private final Path launch = Path.of(System.getProperty(LauncherLink.PROPERTY));
	private PretendFriends friends;

	@Override
	protected void run() {
		this.steps.size(SIZE);
		try (PretendServices services = new PretendServices()) {
			this.friends = services.friends;
			String before = Files.readString(this.launch);
			this.context.setScreen(MainMenu::new);
			this.write(before.replaceFirst("\"accounts\": \\{[^}]*}", services.address()));
			try {
				this.discord(services);
				this.withoutFriends();
				this.requests();
				this.chats();
				this.problems();
				this.removes();
				this.inTheWorld();
				services.closeLauncher();
				this.context.waitFor(game -> Friends.get().list() == null, LONG);
				this.says("The Potent Client launcher is closed");
			} finally {
				this.write(before);
			}
		} catch (IOException e) {
			throw new AssertionError(e);
		}
		this.context.setScreen(MainMenu::new);
		this.context.waitTick();
	}

	/** One button leads to Discord's page, and the game notices when the player has said yes there. */
	private void discord(PretendServices services) {
		List<URI> opened = new ArrayList<>();
		this.context.runOnClient(game -> Hidden.set(DiscordAccount.class, DiscordAccount.get(), "browser", (Consumer<URI>) opened::add));
		this.waitForDiscord(DiscordAccount.State.FREE);
		this.context.waitTicks(20);
		check(this.steps.has("potent-client.community.discord") && this.steps.has("potent-client.community.youtube"), "both have a button");
		for (int[] size : SIZES) {
			this.steps.screenshot("community-main-menu", size);
		}
		this.steps.click("potent-client.community.youtube");
		this.context.waitForScreen(ConfirmLinkScreen.class);
		this.steps.key(InputConstants.KEY_ESCAPE);
		this.context.waitForScreen(MainMenu.class);

		this.steps.click("potent-client.discord.link");
		this.waitForDiscord(DiscordAccount.State.WAITING);
		check(opened.equals(List.of(URI.create(services.discordPage))), "opened: " + opened);
		this.context.waitTicks(3);
		this.steps.screenshot("community-waiting", SIZE);
		services.onDiscord = true;
		this.waitForDiscord(DiscordAccount.State.CONNECTED);
		this.context.waitTicks(2);
		check(!this.steps.has("potent-client.discord.link") && !this.steps.has("potent-client.discord.waiting"), "the button is gone");

		this.context.setScreen(() -> new Hub(new MainMenu(), Hub.Place.COMMUNITY));
		this.context.waitFor(game -> rows(game).contains("is connected"), LONG);
		this.context.waitTicks(20);
		this.steps.screenshot("community-connected", SIZE);
		this.steps.clickRow("Disconnect");
		this.context.waitFor(game -> rows(game).contains("Link Discord"), LONG);
		this.steps.screenshot("community", SIZE);
		services.discordPage = "https://discord.com.evil.example/oauth2/authorize?";
		this.steps.clickRow("Link Discord");
		this.context.waitFor(game -> rows(game).contains("isn't Discord's"), LONG);
		check(opened.size() == 1, "other pages stay closed: " + opened);
		check(services.launcherWasAsked.equals(List.of("discord connect", "discord disconnect", "discord connect")), "asked: " + services.launcherWasAsked);
		this.context.setScreen(MainMenu::new);
	}

	private void waitForDiscord(DiscordAccount.State state) {
		this.context.waitFor(game -> DiscordAccount.get().state() == state, LONG);
	}

	private static String rows(Minecraft game) {
		return Steps.list(game).rows().stream().map(row -> row.getMessage().getString()).collect(Collectors.joining("\n"));
	}

	private void withoutFriends() {
		this.context.waitFor(game -> Friends.get().list() != null, LONG);
		this.steps.click("potent-client.friends.open");
		this.context.waitForScreen(FriendsScreen.class);
		this.says("isn't online yet");
		this.friends.state("off", null);
		this.waitUntilItSays("You can turn it on in the launcher");
		this.context.waitTicks(10);
		this.steps.screenshot("friends-off", SIZE);
		this.friends.state("online", null);
		this.context.waitFor(game -> Friends.get().missing() == null, LONG);
		this.context.waitTicks(10);
		this.steps.screenshot("friends-nobody", SIZE);
	}

	private void requests() {
		this.friends.person(ROBIN, "RobinTester", "asked", null);
		this.friends.person(NOOR, "NoorTester", "blocked", null);
		this.friends.person(SAM, "SamTester", "friend", "26.4.1");
		this.friends.person(KIM, "KimTester", "asking", null);
		this.waitForRow("KimTester");
		check(this.context.computeOnClient(game -> Friends.get().news()) == 1, "a request is something new");
		this.clickPerson("KimTester");
		this.context.waitTicks(10);
		this.steps.screenshot("friends-request", SIZE);
		this.steps.click("potent-client.friends.accept");
		this.waitUntilAsked("accept " + KIM);
		this.context.waitFor(game -> this.widget(game, "text") != null && this.has(game, "text"), LONG);

		this.context.runOnClient(game -> game.gui.screen().setFocused(this.widget(game, "name")));
		this.context.getInput().typeChars("AlexTester");
		this.steps.key(InputConstants.KEY_RETURN);
		this.waitUntilAsked("add AlexTester");
		this.context.waitFor(game -> this.value(game, "name").isEmpty(), LONG);
		this.context.waitTick();
		check(this.message().equals("You asked AlexTester."), "it says that somebody was asked: " + this.message());
		for (String[] other : new String[][] {{"RobinTester", "potent-client.friends.take_back"}, {"NoorTester", "potent-client.friends.unblock"}}) {
			this.clickPerson(other[0]);
			this.context.waitTick();
			check(this.steps.has(other[1]), other[0] + " has a button of their own");
		}
	}

	private void chats() {
		for (int i = 1; i <= 40; i++) {
			this.friends.message(SAM, i % 3 == 0, "Old message " + i, true);
		}
		this.friends.message(SAM, false, "This one is so long that it doesn't fit into one line, so it goes on in the next one and maybe in another one after that. \u00A7cred?", false);
		this.context.waitFor(game -> Friends.get().news() == 1, LONG);
		this.clickPerson("SamTester");
		this.context.waitFor(game -> Friends.get().chat() != null, LONG);
		this.waitUntilAsked("read " + SAM);
		this.context.waitFor(game -> Friends.get().news() == 0, LONG);
		this.context.waitTicks(10);
		check(this.context.computeOnClient(game -> this.list(game, "messages").isAtEnd()), "the newest message can be seen");
		check(this.words().contains("cred?") && !this.words().contains("\u00A7"), "nobody can colour the letters");

		this.context.getInput().typeChars("hey Sam");
		check(this.context.computeOnClient(game -> this.value(game, "text")).equals("hey Sam"), "typing goes into the chat at once");
		this.steps.key(InputConstants.KEY_RETURN);
		this.waitUntilAsked("send hey Sam");
		this.context.waitFor(game -> this.value(game, "text").isEmpty() && this.words(game).endsWith("hey Sam"), LONG);
		this.context.waitTicks(5);
		check(this.context.computeOnClient(game -> this.list(game, "messages").isAtEnd()), "the own message can be seen");
		for (int[] size : SIZES) {
			this.steps.size(size);
			this.context.waitTicks(5);
			this.context.runOnClient(game -> Layout.inspect(game, "friends at " + size[0] + "×" + size[1] + " with scale " + size[2]));
			this.steps.screenshot("friends-chat-" + size[0], size);
		}
		check(!this.words().contains("Old message 1 "), "only the newest part is there");
		this.context.runOnClient(game -> Friends.get().loadOlder());
		this.context.waitFor(game -> (this.words(game) + " ").contains("| Old message 1 "), LONG);
		this.context.waitTicks(5);
		// Whoever reads something old isn't taken away from it.
		this.context.runOnClient(game -> this.list(game, "messages").jumpTo(0));
		this.friends.message(SAM, false, "and one more", false);
		this.context.waitFor(game -> this.words(game).endsWith("and one more"), LONG);
		this.context.waitTicks(3);
		check(this.context.computeOnClient(game -> this.list(game, "messages").scrollAmount()) == 0, "it stays where the player reads");
	}

	private void problems() {
		this.friends.problem("You are writing too fast.");
		this.context.getInput().typeChars("lost?");
		this.steps.key(InputConstants.KEY_RETURN);
		this.context.waitFor(game -> Friends.get().message() != null && Friends.get().isProblem(), LONG);
		this.context.waitTicks(3);
		check(this.message().equals("You are writing too fast."), "it is told: " + this.message());
		check(this.context.computeOnClient(game -> this.value(game, "text")).equals("lost?"), "what was typed isn't lost");
		this.steps.screenshot("friends-problem", SIZE);
		this.friends.problem(null);
		this.friends.state("offline", "The friends server can't be reached.");
		this.context.waitFor(game -> !Friends.get().isOnline(), LONG);
		this.context.waitTicks(10);
		int before = this.friends.asked.size();
		this.steps.key(InputConstants.KEY_RETURN);
		this.context.waitTicks(5);
		check(this.friends.asked.size() == before, "nothing is sent without a connection");
		this.steps.screenshot("friends-offline", SIZE);
		this.friends.state("online", null);
		this.context.waitFor(game -> Friends.get().isOnline(), LONG);
		this.context.waitTick();
		this.steps.click("potent-client.friends.hide");
		this.waitUntilAsked("hide true");
		this.context.waitFor(game -> Friends.get().list().hidden(), LONG);
	}

	private void removes() {
		this.clickPerson("KimTester");
		this.context.waitTicks(3);
		this.steps.click("potent-client.friends.remove");
		this.context.waitTicks(5);
		this.steps.screenshot("friends-remove", SIZE);
		this.steps.key(InputConstants.KEY_ESCAPE);
		check(this.isOpen(FriendsScreen.class) && this.context.computeOnClient(game -> this.has(game, "text")), "Escape only closes the question");
		this.steps.click("potent-client.friends.report");
		this.context.waitTicks(5);
		this.steps.screenshot("friends-report", SIZE);
		this.steps.click("potent-client.friends.report.yes");
		this.waitUntilAsked("report " + KIM);
		this.context.waitFor(game -> Friends.get().people().stream().anyMatch(person -> person.id().equals(KIM) && person.is(FriendList.Relation.BLOCKED)), LONG);
		this.friends.person(KIM, "KimTester", "friend", "");
		this.context.waitFor(game -> Friends.get().people().stream().anyMatch(person -> person.id().equals(KIM) && person.is(FriendList.Relation.FRIEND)), LONG);
		this.clickPerson("KimTester");
		this.context.waitTicks(3);
		this.steps.click("potent-client.friends.remove");
		this.steps.click("potent-client.friends.remove.yes");
		this.waitUntilAsked("remove " + KIM);
		this.context.waitFor(game -> this.people(game).stream().noneMatch("KimTester"::equals), LONG);
		this.steps.key(InputConstants.KEY_ESCAPE);
		this.context.waitForScreen(MainMenu.class);
	}

	/** While playing, a card says that somebody has written, and a key opens the chat with them. */
	private void inTheWorld() {
		this.steps.enterWorld();
		this.context.waitTicks(20);
		this.friends.message(SAM, false, "are you coming to the end?", false);
		this.context.waitFor(this::hasCard, LONG);
		this.context.waitTicks(20);
		this.steps.screenshot("friends-card", SIZE);
		this.context.runOnClient(game -> {
			OwnKeys.FRIENDS.setKey(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_P));
			net.minecraft.client.KeyMapping.resetMapping();
		});
		this.steps.key(InputConstants.KEY_P);
		this.context.waitForScreen(FriendsScreen.class);
		this.context.waitFor(game -> this.words(game).endsWith("are you coming to the end?"), LONG);
		this.context.waitTicks(10);
		this.steps.screenshot("friends-world", SIZE);
		this.context.waitFor(game -> !this.hasCard(game), LONG);
		this.friends.message(SAM, false, "hello?", false);
		this.context.waitFor(game -> this.words(game).endsWith("hello?"), LONG);
		check(!this.context.computeOnClient(this::hasCard), "there is no card about a chat that is open");
		this.context.setScreen(() -> null);
		this.context.runOnClient(game -> PotentClient.settings().friendCards = false);
		this.friends.message(SAM, false, "ok bye", false);
		this.context.waitFor(game -> Friends.get().news() == 1, LONG);
		check(!this.context.computeOnClient(this::hasCard), "cards can be switched off");
		this.context.runOnClient(game -> PotentClient.settings().friendCards = true);
		this.leaveWorld();
	}

	private boolean hasCard(Minecraft game) {
		return game.gui.toastManager().getToast(FriendCard.class, SAM) != null;
	}

	private void says(String text) {
		String now = this.context.computeOnClient(game -> String.valueOf(Friends.get().missing() == null ? null : Friends.get().missing().getString()));
		check(now.contains(text), "it says \"" + text + "\": " + now);
	}

	private void waitUntilItSays(String text) {
		this.context.waitFor(game -> Friends.get().missing() != null && Friends.get().missing().getString().contains(text), LONG);
	}

	private void waitUntilAsked(String what) {
		this.context.waitFor(game -> this.friends.asked.contains(what), LONG);
	}

	private String message() {
		return this.context.computeOnClient(game -> Friends.get().message() == null ? "" : Friends.get().message().getString());
	}

	private AbstractWidget widget(Minecraft game, String field) {
		return game.gui.screen() instanceof FriendsScreen screen ? (AbstractWidget) Hidden.get(FriendsScreen.class, screen, field) : null;
	}

	private boolean has(Minecraft game, String field) {
		return game.gui.screen().children().contains(this.widget(game, field));
	}

	private String value(Minecraft game, String field) {
		return ((TextField) this.widget(game, field)).getValue();
	}

	private ScrollList list(Minecraft game, String field) {
		return (ScrollList) this.widget(game, field);
	}

	private List<String> people(Minecraft game) {
		return this.list(game, "people").rows().stream().map(row -> row.getMessage().getString()).toList();
	}

	/** Everything in the open chat. */
	private String words(Minecraft game) {
		return String.join(" | ", this.list(game, "messages").rows().stream().map(row -> row.getMessage().getString()).toList());
	}

	private String words() {
		return this.context.computeOnClient(this::words);
	}

	private void waitForRow(String name) {
		this.context.waitFor(game -> this.people(game).contains(name), LONG);
		this.context.waitTicks(2);
	}

	/** Clicks where the row is drawn. */
	private void clickPerson(String name) {
		this.waitForRow(name);
		double[] place = this.context.computeOnClient(game -> {
			Row row = this.list(game, "people").rows().stream().filter(one -> one.getMessage().getString().equals(name)).findFirst().orElseThrow();
			return new double[] {row.getX() + row.getWidth() / 2.0, row.getY() + row.getHeight() / 2.0};
		});
		this.steps.pointAt(place[0], place[1]);
		this.context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
		this.context.waitTick();
	}

	/** In one step, as the launcher does it. */
	private void write(String text) throws IOException {
		Path unfinished = this.launch.resolveSibling("launch.json.part");
		Files.writeString(unfinished, text);
		Files.move(unfinished, this.launch, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
	}
}
