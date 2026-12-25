package io.github.dpotentt.potentclient.game;

import com.mojang.util.UndashedUuid;
import io.github.dpotentt.potentclient.PotentClient;
import io.github.dpotentt.potentclient.link.AccountLine;
import io.github.dpotentt.potentclient.link.FriendList;
import io.github.dpotentt.potentclient.link.FriendList.Chat;
import io.github.dpotentt.potentclient.link.FriendList.Friend;
import io.github.dpotentt.potentclient.link.FriendList.Relation;
import io.github.dpotentt.potentclient.link.LauncherLink;
import io.github.dpotentt.potentclient.ui.Texts;
import io.github.dpotentt.potentclient.ui.friends.FriendCard;
import io.github.dpotentt.potentclient.ui.friends.FriendsScreen;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;
import net.minecraft.world.entity.player.PlayerSkin;
import net.minecraft.world.item.component.ResolvableProfile;
import org.jspecify.annotations.Nullable;

/**
 * The player's friends and the chat with one of them, as the launcher tells them. Everything here belongs to the game's
 * thread. A thread of its own waits for news from the launcher.
 */
public final class Friends {
	private static final Friends INSTANCE = new Friends();
	/** Isn't the number of any list. */
	private static final long NONE = Long.MAX_VALUE;
	/** Milliseconds until a launcher that was closed is looked for again. */
	private static final long LOOK_AGAIN = 10_000;

	private @Nullable FriendList list;
	/** The newest message of everybody that has been told, or 0 for a request. Nothing before the first list. */
	private @Nullable Map<String, Long> told;
	private @Nullable String open;
	private @Nullable Chat chat;
	private @Nullable Component message;
	private boolean problem;
	private int changes;

	@FunctionalInterface
	private interface Question<T> {
		T ask(AccountLine line) throws IOException, AccountLine.ProblemException;
	}

	private Friends() {
	}

	public static Friends get() {
		return INSTANCE;
	}

	/** The game asks for a skin in the background, and has one of its own until then. */
	public static Supplier<PlayerSkin> skin(String id) {
		ResolvableProfile profile = ResolvableProfile.createUnresolved(UndashedUuid.fromStringLenient(id));
		return () -> Minecraft.getInstance().playerSkinRenderCache().getOrDefault(profile).playerSkin();
	}

	/** Called once, when the game is ready. */
	public void listen(LauncherLink link) {
		if (link.state() == LauncherLink.State.MATCHED) {
			Thread.ofPlatform().daemon().name("Potent Client friends").start(() -> this.listenTo(link));
		}
	}

	/** The launcher answers when something has changed, and otherwise after a while. */
	private void listenTo(LauncherLink link) {
		Minecraft game = Minecraft.getInstance();
		long seen = NONE;
		boolean known = false;
		while (true) {
			FriendList list = null;
			AccountLine line = link.accounts();
			if (line != null) {
				try {
					list = line.friends(seen);
				} catch (IOException | AccountLine.ProblemException e) {
					PotentClient.LOG.debug("The launcher can't be asked about friends: {}", e.toString());
				}
			}
			if (list == null ? known : !known || list.version() != seen) {
				FriendList now = list;
				game.execute(() -> this.take(game, now));
			}
			known = list != null;
			seen = known ? list.version() : NONE;
			if (!known) {
				try {
					Thread.sleep(LOOK_AGAIN);
				} catch (InterruptedException e) {
					return;
				}
			}
		}
	}

	private void take(Minecraft game, @Nullable FriendList now) {
		FriendList before = this.list;
		this.list = now;
		this.changes++;
		if (now == null) {
			return;
		}
		if (before != null && !Objects.equals(before.me(), now.me())) {
			this.told = null;
			this.close();
		}
		Friend partner = now.find(this.open);
		if (partner == null || !partner.is(Relation.FRIEND)) {
			this.chat = null;
		} else if (this.chat == null || !newest(partner).equals(this.chat.messages().isEmpty() ? 0L : this.chat.messages().getLast().id())) {
			this.load(false);
		}
		if (now.state() == FriendList.State.ONLINE) {
			this.tell(game, now);
		}
	}

	private static Long newest(Friend friend) {
		return friend.last() == null ? 0L : friend.last().id();
	}

	/** Shows what is new since the last time, but not what was there when the game started, nor over the list of friends. */
	private void tell(Minecraft game, FriendList now) {
		Map<String, Long> before = this.told;
		Map<String, Long> told = new HashMap<>();
		for (Friend person : now.people()) {
			if (!person.is(Relation.FRIEND) && !person.is(Relation.ASKING)) {
				continue;
			}
			told.put(person.id(), newest(person));
			if (before == null || !PotentClient.settings().friendCards || game.gui.screen() instanceof FriendsScreen) {
				continue;
			}
			Long known = before.get(person.id());
			if (person.is(Relation.ASKING) && known == null) {
				FriendCard.show(game, person, Texts.of("friends.card.asks"));
			} else if (person.unread() > 0 && person.last() != null && person.last().id() > (known == null ? 0 : known)) {
				FriendCard.show(game, person, Component.literal(oneLine(person.last().text())));
			}
		}
		this.told = told;
	}

	/** What somebody has written, without the sign that would change the colours of the game's letters. */
	public static String plain(String text) {
		return text.replace("\u00A7", "");
	}

	public static String oneLine(String text) {
		return plain(text).replaceAll("\\s+", " ");
	}

	/** What the launcher said last, or nothing if it isn't there. */
	public @Nullable FriendList list() {
		return this.list;
	}

	public List<Friend> people() {
		return this.list == null ? List.of() : this.list.people();
	}

	/** Another number after every change of anything here. */
	public int changes() {
		return this.changes;
	}

	public boolean isOnline() {
		return this.list != null && this.list.state() == FriendList.State.ONLINE;
	}

	/** Why there is nothing to see, or nothing if there is. */
	public @Nullable Component missing() {
		if (this.list == null) {
			return Texts.of(PotentClient.link().accounts() == null ? "friends.alone" : "friends.closed");
		}
		return switch (this.list.state()) {
			case UNAVAILABLE -> Texts.of("friends.unavailable");
			case OFF -> Texts.of("friends.off");
			case NO_ACCOUNT -> Texts.of("friends.no_account");
			case CONNECTING, ONLINE, OFFLINE -> null;
		};
	}

	/** Messages that the player hasn't read, and people who ask. */
	public int news() {
		int news = 0;
		for (Friend person : this.people()) {
			news += person.is(Relation.ASKING) ? 1 : person.is(Relation.FRIEND) ? person.unread() : 0;
		}
		return news;
	}

	/** Whose chat is open. */
	public @Nullable String open() {
		return this.open;
	}

	/** The open chat, once it is there. */
	public @Nullable Chat chat() {
		return this.chat;
	}

	/** Something that the player should know. */
	public @Nullable Component message() {
		return this.message;
	}

	/** Whether that says that something didn't work. */
	public boolean isProblem() {
		return this.problem;
	}

	public void forgetMessage() {
		this.message = null;
	}

	private void say(Component message, boolean problem) {
		this.message = message;
		this.problem = problem;
		this.changes++;
	}

	public void open(String id) {
		if (id.equals(this.open)) {
			return;
		}
		this.open = id;
		this.chat = null;
		this.changes++;
		Friend friend = this.list == null ? null : this.list.find(id);
		if (friend != null && friend.is(Relation.FRIEND)) {
			this.load(false);
		}
	}

	public void close() {
		this.open = null;
		this.chat = null;
		this.changes++;
	}

	public void loadOlder() {
		this.load(true);
	}

	private void load(boolean more) {
		String with = this.open;
		if (with != null) {
			this.ask(line -> line.chat(with, more), chat -> {
				// Another one can be open by now.
				if (with.equals(this.open)) {
					this.chat = chat;
				}
			});
		}
	}

	/** @param sent called if it has arrived */
	public void send(String text, Runnable sent) {
		String to = this.open;
		if (to != null) {
			this.ask(line -> {
				line.send(to, text);
				return true;
			}, done -> sent.run());
		}
	}

	public void add(String name, Runnable asked) {
		this.act("add", "name", name, () -> {
			asked.run();
			this.say(Texts.of("friends.added", name), false);
		});
	}

	public void accept(String id) {
		this.act("accept", "id", id, () -> { });
	}

	/** Ends a friendship, or a request in either direction. */
	public void remove(String id) {
		this.act("remove", "id", id, () -> { });
	}

	public void block(String id) {
		this.act("block", "id", id, () -> { });
	}

	/** Shows the owner of the server the chat, and blocks. */
	public void report(String id) {
		this.act("report", "id", id, () -> { });
	}

	public void unblock(String id) {
		this.act("unblock", "id", id, () -> { });
	}

	public void read(String with) {
		this.act("read", "with", with, () -> { });
	}

	/** @param hidden whether the player looks offline to everybody from now on */
	public void hide(boolean hidden) {
		this.ask(line -> {
			line.hide(hidden);
			return true;
		}, done -> { });
	}

	private void act(String what, String key, String value, Runnable then) {
		this.ask(line -> {
			line.friend(what, key, value);
			return true;
		}, done -> then.run());
	}

	private <T> void ask(Question<T> question, Consumer<T> then) {
		Minecraft game = Minecraft.getInstance();
		AccountLine line = PotentClient.link().accounts();
		if (line == null) {
			return;
		}
		Util.nonCriticalIoPool().execute(() -> {
			Runnable result;
			try {
				T answer = question.ask(line);
				result = () -> then.accept(answer);
			} catch (IOException e) {
				result = () -> this.say(Texts.of("friends.closed"), true);
			} catch (AccountLine.ProblemException e) {
				result = () -> this.say(Component.literal(e.getMessage()), true);
			}
			Runnable done = result;
			game.execute(() -> {
				done.run();
				this.changes++;
			});
		});
	}
}
