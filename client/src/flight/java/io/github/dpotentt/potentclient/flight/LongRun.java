package io.github.dpotentt.potentclient.flight;

import com.google.gson.Gson;
import io.github.dpotentt.potentclient.ui.editor.HudEditor;
import io.github.dpotentt.potentclient.ui.hub.Hub;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.ObjDoubleConsumer;
import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import org.jspecify.annotations.Nullable;

/**
 * Plays without a player for as long as it is told to: flies, meets mobs, visits the other dimensions, opens menus, changes
 * the size of the window and the settings, and loads everything again. After every round, in the main menu, it notes down
 * how much memory the game has. {@code benchmarks/long-run.py} starts it and reads the result.
 */
final class LongRun {
	private static final @Nullable String MINUTES = System.getenv("POTENT_FLIGHT_MINUTES");
	private static final int DISTANCE = 12;
	private static final double SPEED = 30, LENGTH = 600;
	/** Something is wrong if one part takes longer than this many seconds. */
	private static final double PATIENCE = 120;
	private static final String[] MOBS = {"zombie", "skeleton", "creeper", "spider", "enderman", "witch", "sheep", "cow", "wolf", "villager",
		"iron_golem", "blaze", "slime", "phantom", "bee", "allay", "warden", "horse", "guardian", "ghast"};

	/** Something to do. It is over after its time, but not before it is done. */
	private record Part(String name, double seconds, Consumer<Minecraft> start, ObjDoubleConsumer<Minecraft> during, Predicate<Minecraft> isDone) {
	}

	private final long begin = System.nanoTime();
	private final Deque<Part> parts = new ArrayDeque<>();
	private final List<Map<String, Object>> rounds = new ArrayList<>();
	private @Nullable Part part;
	private boolean hasStarted;
	private boolean isOver;
	private long since;
	private long frames;

	static boolean isWanted() {
		return MINUTES != null;
	}

	/** Called before every frame. */
	void next(Minecraft game, Path result) throws IOException {
		this.frames++;
		if (this.isOver || this.part == null && !(game.isGameLoadFinished() && game.gui.screen() != null && game.gui.overlay() == null)) {
			return;
		}
		if (this.part == null) {
			this.go(game);
			return;
		}
		if (!this.hasStarted) {
			// Some of what happens here draws frames by itself.
			return;
		}
		double seconds = (System.nanoTime() - this.since) / 1e9;
		this.part.during.accept(game, seconds);
		if (seconds >= this.part.seconds && this.part.isDone.test(game)) {
			if (this.parts.isEmpty()) {
				this.note();
				if ((System.nanoTime() - this.begin) / 60e9 >= Double.parseDouble(MINUTES)) {
					this.isOver = true;
					this.write(result);
					game.stop();
					return;
				}
			}
			this.go(game);
		} else if (seconds > this.part.seconds + PATIENCE) {
			throw new IllegalStateException("The long run is stuck: " + this.part.name);
		}
	}

	private void go(Minecraft game) {
		if (this.parts.isEmpty()) {
			this.plan(this.rounds.size() + 1);
		}
		this.part = this.parts.remove();
		this.hasStarted = false;
		// Like something that a player clicks on, this happens between two frames.
		game.schedule(() -> {
			this.part.start.accept(game);
			this.hasStarted = true;
			this.since = System.nanoTime();
		});
	}

	private void add(String name, double seconds, Consumer<Minecraft> start) {
		this.add(name, seconds, start, (game, now) -> {
		});
	}

	private void add(String name, double seconds, Consumer<Minecraft> start, ObjDoubleConsumer<Minecraft> during) {
		this.parts.add(new Part(name, seconds, start, during, game -> true));
	}

	private void add(String name, double seconds, Consumer<Minecraft> start, Predicate<Minecraft> isDone) {
		this.parts.add(new Part(name, seconds, start, (game, now) -> {
		}, isDone));
	}

	/** What happens in a round. It takes about two and a half minutes. */
	private void plan(int round) {
		this.add("opening the world", 5, game -> World.open(game, DISTANCE),
				game -> game.player != null && game.level != null && !(game.gui.screen() instanceof TitleScreen));
		this.add("getting ready", 2, game -> {
			game.gui.setScreen(null);
			World.command(game, "tick unfreeze", "gamemode creative @p", "weather clear", "time set 6000", "kill @e[type=!player]", "tp @p 40 120 40");
			game.player.getAbilities().flying = true;
			game.player.onUpdateAbilities();
		});
		this.add("flying there", LENGTH / SPEED, game -> game.gui.setScreen(null), (game, seconds) -> fly(game, seconds * SPEED, -90, seconds));
		this.add("flying back", LENGTH / SPEED, game -> {
		}, (game, seconds) -> fly(game, LENGTH - seconds * SPEED, 90, seconds));
		this.add("a night with rain and mobs", 15, game -> {
			World.command(game, "time set 18000", "weather thunder", "fill 32 118 32 72 118 72 smooth_stone");
			for (int i = 0; i < 60; i++) {
				World.command(game, "summon " + MOBS[i % MOBS.length] + " " + (34 + i % 8 * 4) + " 119 " + (44 + i / 8 * 3));
			}
		}, (game, seconds) -> look(game, 40, 122, 40, seconds));
		this.add("water and lava", 8, game -> World.command(game, "kill @e[type=!player]", "weather clear", "time set 6000",
				"fill 40 119 48 48 124 56 water", "fill 56 119 48 62 123 54 lava", "fill 50 119 48 52 126 50 glass"),
				(game, seconds) -> look(game, 44, seconds < 5 ? 122 : 121, seconds < 5 ? 40 : 52, seconds));
		this.add("cleaning up", 1, game -> World.command(game, "fill 32 118 32 72 126 72 air", "kill @e[type=!player]"));
		this.add("inventory", 2, game -> game.gui.setScreen(new InventoryScreen(game.player)));
		this.add("pause menu", 2, game -> game.pauseGame(false));
		this.add("HUD", 2, game -> game.gui.setScreen(new HudEditor(null)));
		this.add("settings", 2, game -> game.gui.setScreen(new Hub(null, Hub.Place.MODS)));
		this.add("debug screen", 3, game -> {
			game.gui.setScreen(null);
			game.debugEntries.setOverlayVisible(true);
			game.getDebugOverlay().toggleProfilerChart();
			game.getDebugOverlay().toggleFpsCharts();
		}, (game, seconds) -> look(game, 40, 120, 40, seconds));
		this.add("without debug screen", 0, game -> {
			game.getDebugOverlay().toggleProfilerChart();
			game.getDebugOverlay().toggleFpsCharts();
			game.debugEntries.setOverlayVisible(false);
		});
		int width = Minecraft.getInstance().getWindow().getWidth(), height = Minecraft.getInstance().getWindow().getHeight();
		for (int[] size : new int[][] {{854, 480}, {2560, 1440}, {640, 360}, {width, height}}) {
			this.add("a window of " + size[0] + "×" + size[1], 1, game -> game.getWindow().setWindowed(size[0], size[1]),
					game -> game.getWindow().getWidth() == size[0] && game.getWindow().getHeight() == size[1]);
		}
		this.add("improved transparency", 5, game -> game.options.improvedTransparency().set(true), (game, seconds) -> look(game, 240, 90, 40, seconds));
		this.add("other settings", 6, game -> {
			game.options.improvedTransparency().set(false);
			game.options.renderDistance().set(6);
			game.options.ambientOcclusion().set(false);
			game.options.cutoutLeaves().set(false);
		}, (game, seconds) -> look(game, 240, 90, 40, seconds));
		this.add("usual settings", 6, game -> {
			game.options.renderDistance().set(DISTANCE);
			game.options.ambientOcclusion().set(true);
			game.options.cutoutLeaves().set(true);
		}, (game, seconds) -> look(game, 240, 90, 40, seconds));
		this.add("Nether", 12, game -> World.command(game, "execute in minecraft:the_nether run tp @p 0 70 0 0 10"));
		this.add("End", 10, game -> World.command(game, "execute in minecraft:the_end run tp @p 60 90 60 135 20"));
		this.add("coming back", 5, game -> World.command(game, "execute in minecraft:overworld run tp @p 40 120 40 -90 15"));
		if (round % 3 == 0) {
			this.add("loading everything again", 1, Minecraft::reloadResourcePacks, game -> game.gui.overlay() == null);
		}
		this.add("leaving the world", 4, game -> game.disconnectFromWorld(ClientLevel.DEFAULT_QUIT_MESSAGE),
				game -> game.level == null && game.gui.screen() instanceof TitleScreen);
		this.add("throwing away what nobody needs", 2, game -> System.gc());
	}

	/** Along the way of the benchmark, and looks around meanwhile. */
	private static void fly(Minecraft game, double way, float direction, double seconds) {
		float yaw = direction + (float) Math.sin(seconds / 2) * 60;
		put(game, 40 + Math.clamp(way, 0, LENGTH), 120, 40, yaw, 15 + (float) Math.sin(seconds / 3) * 40);
	}

	private static void look(Minecraft game, double x, double y, double z, double seconds) {
		put(game, x, y, z, (float) Math.sin(seconds / 2) * 45, 15);
	}

	private static void put(Minecraft game, double x, double y, double z, float yaw, float pitch) {
		LocalPlayer player = game.player;
		if (player != null) {
			World.put(player, x, y, z, yaw, pitch);
		}
	}

	private void note() throws IOException {
		Map<String, Object> round = new LinkedHashMap<>();
		round.put("seconds", (System.nanoTime() - this.begin) / 1e9);
		round.put("frames", this.frames);
		round.put("heap", ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed());
		Path process = Path.of("/proc/self");
		if (Files.exists(process)) {
			// What isn't Java's own heap: the renderer, the driver, translated code.
			round.put("native", number(process.resolve("status"), "RssAnon:"));
			round.put("graphics", graphicsMemory(process.resolve("fdinfo")));
		}
		round.put("threads", Thread.getAllStackTraces().size());
		this.rounds.add(round);
		StringBuilder line = new StringBuilder();
		round.forEach((name, value) -> line.append(", ").append(name).append(' ')
				.append(value instanceof Long bytes && bytes > 1 << 24 ? bytes / 1_000_000 + " MB" : String.format(Locale.ROOT, "%.0f", ((Number) value).doubleValue())));
		System.out.println("Long run: round " + this.rounds.size() + line);
	}

	/** The number behind a word in one of the system's lists. */
	private static long number(Path file, String word) throws IOException {
		return Files.readAllLines(file).stream().filter(line -> line.startsWith(word)).mapToLong(line -> bytes(line.substring(word.length()))).sum();
	}

	private static long bytes(String text) {
		String[] words = text.trim().split("\\s+");
		long factor = words.length < 2 ? 1 : switch (words[1].toLowerCase(Locale.ROOT)) {
			case "kb", "kib" -> 1024;
			case "mib" -> 1024 * 1024;
			default -> 1;
		};
		return Long.parseLong(words[0]) * factor;
	}

	/** What the driver has for this game, in the graphics card's memory and in the computer's. The system tells it for each connection. */
	private static long graphicsMemory(Path folder) throws IOException {
		Set<String> seen = new HashSet<>();
		long sum = 0;
		try (DirectoryStream<Path> files = Files.newDirectoryStream(folder)) {
			for (Path file : files) {
				List<String> lines;
				try {
					lines = Files.readAllLines(file);
				} catch (IOException closedMeanwhile) {
					continue;
				}
				String client = lines.stream().filter(line -> line.startsWith("drm-client-id:")).findFirst().orElse(null);
				if (client != null && seen.add(client)) {
					sum += lines.stream().filter(line -> line.startsWith("drm-total-")).mapToLong(line -> bytes(line.substring(line.indexOf(':') + 1))).sum();
				}
			}
		}
		return sum;
	}

	private void write(Path result) throws IOException {
		Map<String, Object> all = World.graphics();
		all.put("rounds", this.rounds);
		Files.writeString(result, new Gson().toJson(all));
	}
}
