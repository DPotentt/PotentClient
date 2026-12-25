package io.github.dpotentt.potentclient;

import io.github.dpotentt.potentclient.hud.PotentHud;
import io.github.dpotentt.potentclient.game.CloseSignal;
import io.github.dpotentt.potentclient.game.Friends;
import io.github.dpotentt.potentclient.game.GameDetails;
import io.github.dpotentt.potentclient.game.LiveSettings;
import io.github.dpotentt.potentclient.game.ShaderGate;
import io.github.dpotentt.potentclient.link.LaunchFile;
import io.github.dpotentt.potentclient.link.LauncherLink;
import io.github.dpotentt.potentclient.renderer.WgpuBackend;
import io.github.dpotentt.potentclient.settings.ClientSettings;
import io.github.dpotentt.potentclient.settings.SavedFile;
import io.github.dpotentt.potentclient.ui.MenuButton;
import io.github.dpotentt.potentclient.ui.ScreenHook;
import io.github.dpotentt.potentclient.ui.draw.Motion;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.lang.management.ManagementFactory;
import java.nio.file.Path;
import java.util.Objects;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.GenericMessageScreen;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class PotentClient implements ClientModInitializer {
	public static final String ID = "potent-client";
	public static final Logger LOG = LoggerFactory.getLogger("Potent Client");
	/** Every shader of the game is made ready behind it. */
	public static final ShaderGate SHADERS = new ShaderGate();

	/** Read when it is needed for the first time. */
	private static final class Saved {
		private static final SavedFile<ClientSettings> FILE = new SavedFile<>(folder().resolve("settings.json"),
				ClientSettings.FORMAT, ClientSettings.class, ClientSettings::new);
		private static final ClientSettings SETTINGS = FILE.read();
	}

	private static @Nullable LauncherLink launcher;

	private boolean ready;

	@Override
	public void onInitializeClient() {
		Motion.still(!settings().animations);
		String version = GameDetails.modVersion(ID);
		LauncherLink link = LauncherLink.open(System.getProperty(LauncherLink.PROPERTY), version);
		launcher = link;
		LaunchFile launch = link.atStart();
		switch (link.state()) {
			case ALONE -> LOG.info("Potent Client {}, started without its launcher", version);
			case UNREADABLE -> LOG.warn("Potent Client {}; the launcher is from another release", version);
			case OTHER_VERSION -> LOG.warn("Potent Client {} is running, but the launcher brought {}. "
					+ "Is there another copy in the mods folder?", version, launch == null ? "?" : launch.modVersion());
			case MATCHED -> LOG.info("Potent Client {}, started by its launcher", version);
		}

		try {
			CloseSignal.listen(() -> Minecraft.getInstance().stop());
		} catch (ReflectiveOperationException | IllegalArgumentException e) {
			// Then the game ends without closing its window, as it does without this mod.
			LOG.debug("This Java doesn't tell when the game should close", e);
		}

		PotentHud.addOwnElements();
		ScreenHook.listen((screen, add) -> {
			// The first screen only says that the game is loading.
			if (!this.ready && !(screen instanceof GenericMessageScreen)) {
				this.ready = true;
				onReady(Minecraft.getInstance(), link);
			}
			MenuButton.addTo(screen, add);
		});
	}

	private static void onReady(Minecraft game, LauncherLink link) {
		long now = System.currentTimeMillis();
		GameDetails details = GameDetails.read();
		LaunchFile launch = link.atStart();
		if (launch != null) {
			LiveSettings.useExactFrameLimit(game, launch.settings());
		}
		if (Improvements.isWanted("cores")) {
			Cores.watch();
		}
		link.follow((before, after) -> game.execute(() -> LiveSettings.apply(game, before, after)));
		Friends.get().listen(link);
		// Files and Java's own statistics aren't needed for the picture, so they don't hold it up.
		Thread.ofPlatform().daemon().name("Potent Client answer").start(() -> {
			long startedAt = ManagementFactory.getRuntimeMXBean().getStartTime();
			link.answer(now - startedAt, details.graphics(), details.device(), WgpuBackend.problem());
		});
	}

	/** The connection to the launcher that started the game, if it was one of ours. */
	public static LauncherLink link() {
		return Objects.requireNonNull(launcher, "Potent Client isn't ready yet");
	}

	/** What the player has chosen. Call {@link #settingsChanged} after changing something. */
	public static ClientSettings settings() {
		return Saved.SETTINGS;
	}

	public static void settingsChanged() {
		Motion.still(!settings().animations);
		Saved.FILE.write(settings());
	}

	/** Where the mod keeps its own files. */
	public static Path folder() {
		return FabricLoader.getInstance().getConfigDir().resolve(ID);
	}

	/** Opens a file from the mod's own assets. */
	public static InputStream resource(String path) throws IOException {
		InputStream file = PotentClient.class.getResourceAsStream("/assets/" + ID + "/" + path);
		if (file == null) {
			throw new FileNotFoundException("Potent Client is missing its file " + path);
		}
		return file;
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(ID, path);
	}
}
