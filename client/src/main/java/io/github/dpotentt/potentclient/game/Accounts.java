package io.github.dpotentt.potentclient.game;

import com.mojang.authlib.services.ProfileResult;
import com.mojang.util.UndashedUuid;
import io.github.dpotentt.potentclient.PotentClient;
import io.github.dpotentt.potentclient.link.AccountLine;
import io.github.dpotentt.potentclient.link.AccountLine.Player;
import io.github.dpotentt.potentclient.ui.Texts;
import java.io.IOException;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;
import net.minecraft.world.item.component.ResolvableProfile;
import org.jspecify.annotations.Nullable;

/**
 * The accounts that are signed in to the launcher, and the way from one to another. Everything here belongs to the game's
 * thread. The launcher and Mojang are asked on another one.
 */
public final class Accounts {
	private static final Accounts INSTANCE = new Accounts();

	private List<Player> players = List.of();
	private boolean asking;
	private boolean closed;
	private @Nullable Component message;
	private boolean problem;
	private @Nullable String next;
	private @Nullable GameAccount ready;

	public enum State {
		/** The demo needs no account, and only a new start can make it the whole game. */
		DEMO,
		/** The game wasn't started by our launcher, and only that one can be asked. */
		ALONE,
		/** The launcher was closed since then. */
		CLOSED,
		OPEN
	}

	/**
	 * Everything there is to show.
	 *
	 * @param active  id of the account that plays
	 * @param next    id of the one that will play in a moment
	 * @param message something that the player should know
	 * @param problem whether it says that something didn't work
	 */
	public record View(
			State state, List<Player> players, String active, @Nullable String next, @Nullable Component message, boolean problem) {
	}

	@FunctionalInterface
	private interface Question<T> {
		T ask(AccountLine line) throws IOException, AccountLine.ProblemException;
	}

	private Accounts() {
	}

	public static Accounts get() {
		return INSTANCE;
	}

	/** Who plays at the moment. */
	public static ResolvableProfile current(Minecraft game) {
		ProfileResult known = game.profileFuture.getNow(null);
		return known == null ? ResolvableProfile.createUnresolved(game.getUser().getProfileId()) : ResolvableProfile.createResolved(known.profile());
	}

	public View view(Minecraft game) {
		State state = State.OPEN;
		if (game.isDemo()) {
			state = State.DEMO;
		} else if (PotentClient.link().accounts() == null || game.isOfflineDeveloperMode()) {
			state = State.ALONE;
		} else if (this.closed) {
			state = State.CLOSED;
		}
		return new View(state, this.players, UndashedUuid.toString(game.getUser().getProfileId()), this.next, this.message, this.problem);
	}

	/** The player has read what was said, or doesn't want to. */
	public void forget() {
		this.message = null;
		this.problem = false;
	}

	/** Whether something didn't work, and the player hasn't seen it yet. */
	public boolean hasProblem() {
		return this.problem;
	}

	/** Whether another account will play in a moment. */
	public boolean isSwitching() {
		return this.next != null;
	}

	/** Asks who is signed in to the launcher now. */
	public void refresh() {
		if (this.asking) {
			return;
		}
		this.asking = true;
		this.ask(AccountLine::accounts, players -> this.players = players, () -> this.asking = false);
	}

	/** The game goes on with that account as soon as {@link #finish} is called. */
	public void switchTo(Player player) {
		Minecraft game = Minecraft.getInstance();
		if (this.next != null) {
			return;
		}
		this.forget();
		this.next = player.id();
		this.ask(line -> GameAccount.prepare(game, line.switchTo(player.id())), account -> this.ready = account, () -> {
			if (this.ready == null) {
				this.next = null;
				this.refresh();
			}
		});
	}

	/** Lets the player sign in to one more account, or again to one that needs it. */
	public void signIn() {
		this.forget();
		this.ask(line -> {
			line.signIn();
			return true;
		}, done -> this.say(Texts.of("accounts.adding"), false), () -> { });
	}

	/**
	 * The main menu calls this all the time, because nothing there belongs to a world or a server.
	 *
	 * @return whether another account plays from now on
	 */
	public boolean finish(Minecraft game) {
		GameAccount account = this.ready;
		if (account == null) {
			return false;
		}
		this.ready = null;
		this.next = null;
		account.play(game);
		return true;
	}

	private void say(Component message, boolean problem) {
		this.message = message;
		this.problem = problem;
	}

	/** @param afterwards whether it worked or not */
	private <T> void ask(Question<T> question, Consumer<T> then, Runnable afterwards) {
		Minecraft game = Minecraft.getInstance();
		AccountLine line = PotentClient.link().accounts();
		if (line == null) {
			afterwards.run();
			return;
		}
		Util.nonCriticalIoPool().execute(() -> {
			Runnable result;
			try {
				T answer = question.ask(line);
				result = () -> {
					this.closed = false;
					then.accept(answer);
				};
			} catch (IOException e) {
				result = () -> {
					if (!this.closed) {
						PotentClient.LOG.info("The launcher can't be asked about accounts: {}", e.toString());
					}
					this.closed = true;
				};
			} catch (AccountLine.ProblemException e) {
				result = () -> {
					this.closed = false;
					this.say(Component.literal(e.getMessage()), true);
				};
			} catch (RuntimeException e) {
				PotentClient.LOG.error("The account can't be used", e);
				result = () -> this.say(Texts.of("accounts.failed"), true);
			}
			Runnable done = result;
			game.execute(() -> {
				done.run();
				afterwards.run();
			});
		});
	}
}
