package io.github.dpotentt.potentclient.game;

import io.github.dpotentt.potentclient.PotentClient;
import io.github.dpotentt.potentclient.link.LauncherSettings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;

/** Puts the launcher's settings into the running game. */
public final class LiveSettings {
	/** The game's own value for "no limit". */
	private static final int UNLIMITED = 260;

	private LiveSettings() {
	}

	/**
	 * Changes only what was changed in the launcher, so that settings made in the game stay. Memory and
	 * the graphics backend can't change while the game runs; the launcher uses them at the next start.
	 */
	public static void apply(Minecraft game, LauncherSettings before, LauncherSettings after) {
		Options options = game.options;
		boolean changed = false;
		if (before.vsync() != after.vsync()) {
			options.enableVsync().set(after.vsync());
			changed = true;
		}
		if (before.fullscreen() != after.fullscreen()) {
			options.fullscreen().set(after.fullscreen());
			changed = true;
		}
		if (before.fpsLimit() != after.fpsLimit()) {
			options.framerateLimit().set(gameLimit(after));
			useExactFrameLimit(game, after);
			changed = true;
		}
		if (changed) {
			options.save();
			PotentClient.LOG.info("Settings changed in the launcher: {}", after);
		}
	}

	/**
	 * The game keeps its frame limit in steps of ten, so the launcher's 144 would really be 140. This
	 * makes it exact, unless the player has chosen another limit in the game since.
	 */
	public static void useExactFrameLimit(Minecraft game, LauncherSettings settings) {
		int limit = gameLimit(settings);
		if (game.options.framerateLimit().get() == limit / 10 * 10) {
			game.getFramerateLimitTracker().setFramerateLimit(limit);
		}
	}

	private static int gameLimit(LauncherSettings settings) {
		return settings.fpsLimit() == 0 ? UNLIMITED : settings.fpsLimit();
	}
}
