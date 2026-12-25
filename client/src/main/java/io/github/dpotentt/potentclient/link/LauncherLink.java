package io.github.dpotentt.potentclient.link;

import com.google.gson.JsonArray;
import com.google.gson.JsonParseException;
import io.github.dpotentt.potentclient.PotentClient;
import io.github.dpotentt.potentclient.modules.Modules;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.util.function.BiConsumer;
import net.minecraft.client.Minecraft;
import org.jspecify.annotations.Nullable;

/**
 * The connection to the launcher that started the game. It is two small files in the launcher's data
 * folder: the launcher writes one ({@link LaunchFile}), the mod writes the other ({@link Answer}).
 */
public final class LauncherLink {
	/** The launcher passes the path of the launch file in this Java property. */
	public static final String PROPERTY = "potent.launch";

	private static final Duration CHECK_EVERY = Duration.ofSeconds(1);

	/** Whether the launcher and the mod belong together. */
	public enum State {
		/** The game wasn't started by Potent Client's launcher. */
		ALONE,
		/** The launcher is from a release that this mod doesn't understand, or its file is damaged. */
		UNREADABLE,
		/** The launcher brought another version of the mod than the one that runs. */
		OTHER_VERSION,
		MATCHED
	}

	private final String modVersion;
	private final State state;
	private final @Nullable Path path;
	private final @Nullable LaunchFile atStart;
	private volatile @Nullable LaunchFile latest;
	private @Nullable FileTime lastModified;
	private volatile Bottles bottles = Bottles.EMPTY;
	private @Nullable FileTime bottlesModified;
	private @Nullable FileTime modulesModified;

	private LauncherLink(String modVersion, State state, @Nullable Path path, @Nullable LaunchFile atStart) {
		this.modVersion = modVersion;
		this.state = state;
		this.path = path;
		this.atStart = atStart;
		this.latest = atStart;
	}

	/** @param path the value of {@link #PROPERTY}, or null if the game was started without it */
	public static LauncherLink open(@Nullable String path, String modVersion) {
		if (path == null) {
			return new LauncherLink(modVersion, State.ALONE, null, null);
		}
		Path file = Path.of(path);
		try {
			FileTime modified = Files.getLastModifiedTime(file);
			LaunchFile read = LaunchFile.parse(Files.readString(file));
			State state = read.modVersion().equals(modVersion) ? State.MATCHED : State.OTHER_VERSION;
			LauncherLink link = new LauncherLink(modVersion, state, file, read);
			link.lastModified = modified;
			link.checkBottles();
			return link;
		} catch (IOException | JsonParseException | LaunchFile.OtherFormatException e) {
			PotentClient.LOG.warn("The launcher's message can't be used: {}", e.toString());
			return new LauncherLink(modVersion, State.UNREADABLE, file, null);
		}
	}

	public State state() {
		return this.state;
	}

	public String modVersion() {
		return this.modVersion;
	}

	/** What the launcher said when it started the game. Null unless the state is matched or another version. */
	public @Nullable LaunchFile atStart() {
		return this.atStart;
	}

	/** Like {@link #atStart()}, with the changes made in the launcher since then. */
	public @Nullable LaunchFile latest() {
		return this.latest;
	}

	/** Whose bottle is filled. */
	public Bottles bottles() {
		return this.bottles;
	}

	/** The way to the accounts in the launcher. A launcher that was closed and opened again has another one. */
	public @Nullable AccountLine accounts() {
		LaunchFile file = this.latest;
		return file == null || file.accounts() == null ? null : new AccountLine(file.accounts());
	}

	/** Tells the launcher that the game is ready. Does nothing if no launcher is waiting for it. */
	public void answer(long readyMs, String graphics, String device, @Nullable String rendererProblem) {
		if (this.path == null) {
			return;
		}
		Answer answer = new Answer(LaunchFile.FORMAT, this.modVersion, readyMs, graphics, device, rendererProblem);
		try {
			answer.write(this.path.resolveSibling("answer.json"));
		} catch (IOException e) {
			PotentClient.LOG.warn("The launcher can't be told that the game is ready: {}", e.toString());
		}
	}

	/**
	 * Follows the launcher's settings while the game runs. One look at the files' dates per second, on a
	 * thread of its own, is all it costs.
	 *
	 * @param onChange gets the settings before and after a change, on that thread
	 */
	public void follow(BiConsumer<LauncherSettings, LauncherSettings> onChange) {
		if (this.atStart == null) {
			return;
		}
		Thread.ofPlatform().daemon().name("Potent Client settings").start(() -> {
			try {
				this.checkModules();
				while (true) {
					Thread.sleep(CHECK_EVERY);
					this.check(onChange);
					this.checkBottles();
					this.checkModules();
				}
			} catch (InterruptedException e) {
				// The game is closing.
			}
		});
	}

	/** The player's modules. There is no file until the launcher has some. */
	private void checkModules() {
		if (this.path == null) {
			return;
		}
		try {
			Path file = this.path.resolveSibling("modules.json");
			FileTime modified = Files.getLastModifiedTime(file);
			if (!modified.equals(this.modulesModified)) {
				this.modulesModified = modified;
				JsonArray modules = Modules.parse(Files.readString(file));
				Minecraft.getInstance().execute(() -> Modules.use(modules));
			}
		} catch (NoSuchFileException e) {
			// The player has never made any.
		} catch (IOException | JsonParseException e) {
			PotentClient.LOG.warn("The modules can't be read: {}", e.toString());
		}
	}

	/** Nobody misses anything if it doesn't work. */
	void checkBottles() {
		if (this.path == null) {
			return;
		}
		try {
			Path file = this.path.resolveSibling("plus.json");
			FileTime modified = Files.getLastModifiedTime(file);
			if (!modified.equals(this.bottlesModified)) {
				this.bottlesModified = modified;
				this.bottles = Bottles.parse(Files.readString(file));
			}
		} catch (NoSuchFileException e) {
			// A launcher without a server doesn't know about anybody.
		} catch (IOException | JsonParseException e) {
			PotentClient.LOG.warn("It isn't known whose bottle is filled: {}", e.toString());
		}
	}

	void check(BiConsumer<LauncherSettings, LauncherSettings> onChange) {
		Path file = this.path;
		LaunchFile before = this.latest;
		if (file == null || before == null) {
			return;
		}
		try {
			FileTime modified = Files.getLastModifiedTime(file);
			if (modified.equals(this.lastModified)) {
				return;
			}
			this.lastModified = modified;
			LaunchFile after = LaunchFile.parse(Files.readString(file));
			this.latest = after;
			if (!after.settings().equals(before.settings())) {
				onChange.accept(before.settings(), after.settings());
			}
		} catch (NoSuchFileException e) {
			// The launcher's data folder was moved or deleted. The settings stay as they are.
		} catch (IOException | JsonParseException | LaunchFile.OtherFormatException e) {
			PotentClient.LOG.warn("The launcher's new settings can't be used: {}", e.toString());
		}
	}
}
