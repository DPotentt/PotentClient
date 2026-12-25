package io.github.dpotentt.potentclient.gametest;

import static io.github.dpotentt.potentclient.gametest.Steps.check;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.dpotentt.potentclient.link.LauncherLink;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import net.minecraft.client.Minecraft;
//? if >=26.3
import org.lwjgl.sdl.SDLVideo;
//? else
//- import org.lwjgl.glfw.GLFW;
//? end

/** Plays the launcher's part: the test run starts the game with a launch file, like the launcher does. */
public final class LauncherTest extends GameTest {
	private static final int TEN_SECONDS = 200;

	private final Path launch = Path.of(System.getProperty(LauncherLink.PROPERTY));
	private String text = "";

	@Override
	protected void run() {
		this.steps.size(new int[] {1280, 720, 3});
		try {
			this.text = Files.readString(this.launch);
			String start = this.text;
			this.answers();
			this.followsTheLauncher();
			this.openPageFollows();
			this.write(start);
		} catch (IOException e) {
			throw new AssertionError(e);
		}
	}

	private void answers() throws IOException {
		Path file = this.launch.resolveSibling("answer.json");
		this.context.waitFor(game -> Files.exists(file), TEN_SECONDS);
		JsonObject answer = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
		long ready = answer.get("ready_ms").getAsLong();
		check(ready > 500 && ready < 600_000, "a believable start time: " + ready + " ms");
		check(!answer.get("graphics").getAsString().isEmpty(), "the graphics backend is named");
	}

	private void followsTheLauncher() throws IOException {
		this.context.runOnClient(game -> {
			game.options.framerateLimit().set(200);
			game.options.enableVsync().set(false);
		});

		// Only VSync changes in the launcher, so the limit that was chosen in the game stays.
		this.change("\"vsync\": true", "\"vsync\": false");
		this.context.waitTicks(40);
		this.change("\"vsync\": false", "\"vsync\": true");
		this.context.waitFor(game -> game.options.enableVsync().get(), TEN_SECONDS);
		check(this.context.computeOnClient(game -> game.options.framerateLimit().get()) == 200, "the limit chosen in the game stays");

		// The game itself would make 140 out of 144.
		this.change("\"fps_limit\": 144", "\"fps_limit\": 75");
		this.context.waitFor(game -> exactLimit(game) == 75, TEN_SECONDS);
		this.change("\"fps_limit\": 75", "\"fps_limit\": 0");
		this.context.waitFor(game -> exactLimit(game) == 260, TEN_SECONDS);

		this.change("\"fullscreen\": false", "\"fullscreen\": true");
		this.context.waitFor(game -> game.options.fullscreen().get() && isFullscreen(game), TEN_SECONDS);
		this.change("\"fullscreen\": true", "\"fullscreen\": false");
		// While the window changes, the game asks where the real mouse is, which would move the test's mouse.
		this.context.waitFor(game -> !game.options.fullscreen().get() && !isFullscreen(game), TEN_SECONDS);
		this.context.waitTicks(5);
		check(Files.readString(Path.of("options.txt")).contains("maxFps:260"), "the change is saved");
	}

	/** The page with the versions shows a change without being opened again. */
	private void openPageFollows() throws IOException {
		this.steps.size(new int[] {1280, 720, 3});
		this.openPage("potent-client.name");
		check(this.steps.value("Frame rate").equals("No limit, VSync on"), "the page starts with the settings of now");
		check(this.steps.value("Memory").equals("4 GB"), "the memory is what the game was started with");
		this.change("\"fps_limit\": 0", "\"fps_limit\": 60");
		this.change("\"memory_mb\": 4096", "\"memory_mb\": 6144");
		this.context.waitTicks(40);
		check(this.steps.value("Frame rate").equals("Up to 60 FPS, VSync on"), "the open page shows the new limit: "
				+ this.steps.value("Frame rate"));
		check(this.steps.value("Memory").equals("4 GB, next time 6 GB"), "the open page shows both amounts: " + this.steps.value("Memory"));
		this.done();
	}

	/** Outside a world the game shows at most 60 pictures per second, whatever the limit is. */
	private static int exactLimit(Minecraft game) {
		try {
			return Hidden.field(game.getFramerateLimitTracker().getClass(), "framerateLimit").getInt(game.getFramerateLimitTracker());
		} catch (ReflectiveOperationException e) {
			throw new AssertionError(e);
		}
	}

	/** What the window system says, not only what the game was asked to do. */
	private static boolean isFullscreen(Minecraft game) {
		//? if >=26.3
		return (SDLVideo.SDL_GetWindowFlags(game.getWindow().handle()) & SDLVideo.SDL_WINDOW_FULLSCREEN) != 0;
		//? else
		//- return GLFW.glfwGetWindowMonitor(game.getWindow().handle()) != 0;
		//? end
	}

	private void change(String from, String to) throws IOException {
		check(this.text.contains(from), "the launch file contains " + from);
		this.write(this.text.replace(from, to));
	}

	/** In one step, as the launcher does it. */
	private void write(String changed) throws IOException {
		this.text = changed;
		Path unfinished = this.launch.resolveSibling("launch.json.part");
		Files.writeString(unfinished, changed);
		Files.move(unfinished, this.launch, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
	}
}
