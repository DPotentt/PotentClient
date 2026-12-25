package io.github.dpotentt.potentclient.performance;

import com.mojang.blaze3d.platform.Monitor;
import net.minecraft.client.Minecraft;
import org.jspecify.annotations.Nullable;

/** How well the game runs while somebody plays, for the page about it and for the HUD. */
public final class Performance {
	/** How far back everything goes. */
	public static final int SECONDS = 60;
	/** The graphics card is asked this often how long a frame takes it. Asking for every frame would cost some of them. */
	private static final long CARD_EVERY = 250_000_000L;
	private static final int CARD_KEPT = 4 * SECONDS;

	private static final FrameTimes FRAMES = new FrameTimes();
	private static final int[] CARD = new int[CARD_KEPT];
	private static int cardNext;
	private static int cardCount;
	private static long cardLast;
	private static long cardAsked;
	private static boolean playing;
	private static @Nullable Load load;

	private Performance() {
	}

	/** Called before every frame (see MinecraftMixin). {@code card} is how long the graphics card took for the last one that it was asked about. */
	public static void frame(Minecraft game, long card) {
		playing = game.level != null && game.gui.screen() == null && game.gui.overlay() == null;
		FRAMES.frame(System.nanoTime(), playing);
		if (load == null) {
			if (!playing) {
				return;
			}
			load = new Load();
		}
		load.playing(playing);
		if (playing && card > 0 && card != cardLast) {
			CARD[cardNext] = (int) Math.min(card, Integer.MAX_VALUE);
			cardNext = (cardNext + 1) % CARD_KEPT;
			cardCount = Math.min(cardCount + 1, CARD_KEPT);
			cardLast = card;
		}
	}

	/** @return whether the graphics card should tell how long it takes for this frame */
	public static boolean asksCard() {
		long now = System.nanoTime();
		if (!playing || now - cardAsked < CARD_EVERY) {
			return false;
		}
		cardAsked = now;
		return true;
	}

	public static FrameTimes frames() {
		return FRAMES;
	}

	/** Forgets everything, for something new to compare with. */
	public static void clear() {
		FRAMES.clear();
		cardCount = 0;
		cardNext = 0;
	}

	/** @return the last minute that somebody was playing */
	public static Report report(Minecraft game) {
		int[] times = FRAMES.newest(Integer.MAX_VALUE, SECONDS * 1_000_000_000L);
		Summary summary = Summary.of(times);
		double card = 0;
		for (int i = 0; i < cardCount; i++) {
			card += CARD[i] / 1e6 / cardCount;
		}
		Load.Second used = load == null ? null : load.average((int) Math.max(1, Math.round(summary.seconds())));
		int limit = game.options.framerateLimit().get();
		boolean vsync = game.options.enableVsync().get();
		return new Report(times, summary, card, used, limit >= Report.NO_LIMIT ? 0 : limit, vsync ? refreshRate(game) : 0);
	}

	private static int refreshRate(Minecraft game) {
		Monitor monitor = game.getWindow().findBestMonitor();
		return monitor == null ? 0 : Math.round(monitor.currentMode().getRefreshRate());
	}
}
