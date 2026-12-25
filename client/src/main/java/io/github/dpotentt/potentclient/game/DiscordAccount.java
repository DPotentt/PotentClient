package io.github.dpotentt.potentclient.game;

import io.github.dpotentt.potentclient.PotentClient;
import io.github.dpotentt.potentclient.link.AccountLine;
import io.github.dpotentt.potentclient.ui.Texts;
import java.io.IOException;
import java.net.URI;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;
import org.jspecify.annotations.Nullable;

/**
 * The player's account on Discord. They press a button, Discord asks them in the browser, and tells our server who they are. The
 * launcher knows that server. Everything here belongs to the game's thread; the launcher is asked on another one.
 */
public final class DiscordAccount {
	/** How it stands. */
	public enum State {
		/** Nobody can say, or hasn't yet. */
		UNKNOWN,
		/** No account is connected. */
		FREE,
		/** Discord's page is open. */
		WAITING,
		CONNECTED
	}

	private static final DiscordAccount INSTANCE = new DiscordAccount();
	/** The only page that is opened, whatever the launcher says. */
	private static final String PAGE = "https://discord.com/oauth2/authorize?";
	/** Milliseconds between two looks while the player is on that page, or while the launcher doesn't answer. */
	private static final long LOOK_AGAIN = 3_000;
	/** So long our server waits for them. */
	private static final long PATIENCE = 15 * 60 * 1000;

	//? if >=26.3
	private Consumer<URI> browser = page -> com.mojang.blaze3d.Blaze3D.openUri(page);
	//? else
	//- private Consumer<URI> browser = page -> Util.getPlatform().openUri(page);
	//? end
	private State state = State.UNKNOWN;
	private boolean fresh;
	private long waitUntil;
	private long lookAt;
	private boolean asking;
	/** Which player this is about: goes up when it is another one. */
	private int player;
	private @Nullable Component problem;
	private int changes;

	private DiscordAccount() {
	}

	public static DiscordAccount get() {
		return INSTANCE;
	}

	/** Whether there is a launcher that can be asked. */
	public boolean isThere() {
		return PotentClient.link().accounts() != null;
	}

	public State state() {
		return this.state;
	}

	public @Nullable Component problem() {
		return this.problem;
	}

	/** Another number after every change. */
	public int changes() {
		return this.changes;
	}

	public void connect() {
		this.ask("connect");
	}

	public void disconnect() {
		this.ask("disconnect");
	}

	/** Somebody has come to look. */
	public void look() {
		this.fresh = false;
		this.lookAt = 0;
		this.problem = null;
	}

	/** Another account plays now. */
	public void forget() {
		this.player++;
		this.asking = false;
		this.state = State.UNKNOWN;
		this.changes++;
		this.look();
	}

	/** Called while it can be seen. */
	public void tick() {
		long now = Util.getMillis();
		if (this.state == State.WAITING && now > this.waitUntil) {
			this.state = State.FREE;
			this.changes++;
		}
		if (!this.asking && this.isThere() && (!this.fresh || this.state == State.WAITING) && now > this.lookAt) {
			this.fresh = true;
			this.ask("look");
		}
	}

	private void ask(String what) {
		AccountLine line = PotentClient.link().accounts();
		if (line == null || this.asking) {
			return;
		}
		int player = this.player;
		this.asking = true;
		Util.nonCriticalIoPool().execute(() -> {
			AccountLine.Discord answer = null;
			Component problem = null;
			try {
				answer = line.discord(what);
			} catch (IOException e) {
				if (!what.equals("look")) {
					PotentClient.LOG.info("The launcher can't be asked about Discord: {}", e.toString());
				}
				problem = Texts.of("discord.closed");
			} catch (AccountLine.ProblemException e) {
				problem = Component.literal(e.getMessage());
			}
			AccountLine.Discord now = answer;
			Component wrong = problem;
			Minecraft.getInstance().execute(() -> {
				if (player == this.player) {
					this.take(what, now, wrong);
				}
			});
		});
	}

	private void take(String asked, AccountLine.@Nullable Discord answer, @Nullable Component wrong) {
		long now = Util.getMillis();
		this.asking = false;
		this.lookAt = now + LOOK_AGAIN;
		boolean onlyLooks = asked.equals("look");
		if (onlyLooks && answer == null) {
			// The player hasn't asked for anything, so nothing has gone wrong for them.
			this.fresh = false;
			return;
		}
		this.problem = onlyLooks ? this.problem : wrong;
		if (answer != null) {
			if (answer.connected()) {
				this.state = State.CONNECTED;
			} else if (!onlyLooks || this.state != State.WAITING) {
				this.state = State.FREE;
			}
			if (asked.equals("connect") && this.state == State.FREE) {
				this.open(answer.open(), now);
			}
		}
		this.changes++;
	}

	private void open(@Nullable String page, long now) {
		if (page == null || !page.startsWith(PAGE)) {
			this.problem = Texts.of("discord.wrong_page");
			return;
		}
		this.browser.accept(URI.create(page));
		this.state = State.WAITING;
		this.waitUntil = now + PATIENCE;
	}
}
