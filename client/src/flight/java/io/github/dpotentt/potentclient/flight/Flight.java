package io.github.dpotentt.potentclient.flight;

import com.google.gson.Gson;
import com.sun.management.OperatingSystemMXBean;
import io.github.dpotentt.potentclient.PotentClient;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadInfo;
import java.lang.management.ThreadMXBean;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.util.profiling.ProfilerFiller;
import org.jspecify.annotations.Nullable;

/**
 * Looks at a world from the same places in every game, flies the same way through it, and notes down how long each
 * frame took. {@code benchmarks/flight.py} starts it and reads the result.
 *
 * <p>This is a mod of its own that nobody else gets. The game around it is the one that players have.
 */
public final class Flight {
	/** Where the result goes. Nothing happens here without it. */
	private static final @Nullable String RESULT = System.getenv("POTENT_FLIGHT");
	/** Only visits all places, so that the world is there for the measurements. */
	private static final boolean PREPARES = System.getenv("POTENT_FLIGHT_PREPARE") != null;
	private static final int DISTANCE = (int) number("DISTANCE", 12);
	/** Blocks per second. An elytra with rockets is about this fast. */
	private static final double SPEED = number("SPEED", 30);
	private static final double LENGTH = number("LENGTH", 600);
	private static final double STILL_SECONDS = number("STILL", 5);
	/** The parts of the way that are wanted, or nothing for all of them. */
	private static final String ONLY = System.getenv().getOrDefault("POTENT_FLIGHT_ONLY", "");
	/** How often everything is built again. The first times are for getting warm. */
	private static final int REBUILDS = 8, COLD_REBUILDS = 3;
	/** Whether Potent Client's HUD is there, to find out what it costs. */
	private static final boolean HUD = !"off".equals(System.getenv("POTENT_FLIGHT_HUD"));
	private static final long SECOND = 1_000_000_000L;
	/** The way through the world: from west to east, above the trees. */
	private static final double START_X = 40, START_Z = 40, HEIGHT = 120;

	private static final OperatingSystemMXBean SYSTEM = ManagementFactory.getPlatformMXBean(OperatingSystemMXBean.class);
	private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();

	private static final Parts PARTS = new Parts();

	private static @Nullable Flight running;
	private static @Nullable LongRun longRun;

	private static double number(String name, double usual) {
		String value = System.getenv("POTENT_FLIGHT_" + name);
		return value == null ? usual : Double.parseDouble(value);
	}

	/** Somewhere to stay, or a way to fly. Angles are in degrees, as in the game. */
	private record Leg(String name, double x, double y, double z, float yaw, float pitch, double length, double seconds, boolean counts,
			boolean rebuilds) {
		static Leg still(String name, double x, double y, double z, float yaw, float pitch) {
			return new Leg(name, x, y, z, yaw, pitch, 0, STILL_SECONDS, true, false);
		}

		static Leg flight(String name, boolean counts) {
			return new Leg(name, START_X, HEIGHT, START_Z, -90, 15, LENGTH, LENGTH / SPEED, counts, false);
		}

		/** Has the game build all of the world that can be seen from here, again and again. */
		static Leg rebuild(String name, double x, double y, double z, float yaw, float pitch) {
			return new Leg(name, x, y, z, yaw, pitch, 0, 0, false, true);
		}
	}

	/** How long it took to build everything, and how much of that the threads in the background were busy. */
	private record Rebuild(double seconds, double workerSeconds, int sections) {
	}

	/** What a leg took, in nanoseconds. */
	private static final class Times {
		private long[] values = new long[1 << 14];
		private int count;

		void add(long value) {
			if (this.count == this.values.length) {
				this.values = Arrays.copyOf(this.values, this.count * 2);
			}
			this.values[this.count++] = value;
		}

		long[] all() {
			return Arrays.copyOf(this.values, this.count);
		}
	}

	private enum Step {
		START, OPENING, GOING, SETTLING, WARMING_UP, MEASURING, REBUILDING, FINISHING, DONE
	}

	private final List<Leg> legs = new ArrayList<>();
	private final List<Map<String, Object>> results = new ArrayList<>();
	private Step step = Step.START;
	private int leg = -1;
	private long since;
	private int quietFrames;
	private double toldAfter;
	private int chunks;
	private long lastFrame;
	private long lastCard;
	private long processorBefore;
	private long threadBefore;
	private double processorSeconds;
	private long ended;
	private double threadSeconds;
	private Times frames = new Times();
	private Times card = new Times();
	private final List<Rebuild> rebuilds = new ArrayList<>();
	private long quietSince;
	private double workersThen;
	private final @Nullable Work work = Work.IS_WANTED ? new Work() : null;

	private Flight() {
		// It may have been saved as the other one.
		PotentClient.settings().hud = HUD;
		if (PREPARES) {
			for (double x = 0; x <= LENGTH; x += 64) {
				this.legs.add(new Leg("prepare", START_X + x, HEIGHT, START_Z, -90, 15, 0, 0, false, false));
			}
			return;
		}
		// Java and the graphics driver have to get warm first.
		this.legs.add(Leg.flight("first flight", false));
		this.legs.add(Leg.still("far view", START_X, 150, START_Z, -45, 12));
		this.legs.add(Leg.still("among trees", START_X + 200, 75, START_Z, -90, 0));
		// The game builds its sections from west to east and from north to south, so these two see them from the other side.
		this.legs.add(Leg.still("far view back", START_X, 150, START_Z, 135, 12));
		this.legs.add(Leg.still("among trees back", START_X + 200, 75, START_Z, 90, 0));
		this.legs.add(Leg.still("downwards", START_X + 400, 130, START_Z, -90, 80));
		this.legs.add(Leg.still("sky", START_X, 150, START_Z, 0, -60));
		this.legs.add(Leg.flight("flight", true));
		this.legs.add(Leg.rebuild("rebuild", START_X, 150, START_Z, -45, 12));
		if (!ONLY.isEmpty()) {
			this.legs.removeIf(leg -> !List.of(ONLY.split(",")).contains(leg.name));
		}
	}

	/** How long the game's threads in the background have used the processor, in seconds. */
	private static double workers() {
		double all = 0;
		for (ThreadInfo thread : THREADS.getThreadInfo(THREADS.getAllThreadIds())) {
			if (thread != null && thread.getThreadName().startsWith("Worker-Main")) {
				all += Math.max(THREADS.getThreadCpuTime(thread.getThreadId()), 0) / (double) SECOND;
			}
		}
		return all;
	}

	/** Called when the game wants to know who listens to the parts of a frame. */
	public static ProfilerFiller listen(ProfilerFiller others) {
		return Parts.ARE_WANTED ? ProfilerFiller.combine(others, PARTS) : others;
	}

	/** Called before every frame. {@code card} is how long the graphics card took for the last one that it has told, or 0. */
	public static void beforeFrame(Minecraft game, long card) {
		if (RESULT == null) {
			return;
		}
		try {
			if (LongRun.isWanted()) {
				if (longRun == null) {
					longRun = new LongRun();
				}
				longRun.next(game, Path.of(RESULT));
				return;
			}
			if (running == null) {
				running = new Flight();
			}
			running.next(game, card, System.nanoTime());
		} catch (IOException e) {
			throw new IllegalStateException("The result can't be written", e);
		}
	}

	/** Into the game's log. Older versions replace the usual output with one that only knows whole lines. */
	static void say(String text, Object... values) {
		System.out.println(text.formatted(values));
	}

	private void go(Step step, long now) {
		this.step = step;
		this.since = now;
		this.quietFrames = 0;
		this.toldAfter = 0;
	}

	private void next(Minecraft game, long card, long now) throws IOException {
		double seconds = (now - this.since) / (double) SECOND;
		LocalPlayer player = game.player;
		switch (this.step) {
			case START -> {
				if (game.isGameLoadFinished() && game.gui.screen() != null && game.gui.overlay() == null) {
					// Opening a world draws frames, too, so this has to come first.
					this.go(Step.OPENING, now);
					World.open(game, DISTANCE);
				}
			}
			case OPENING -> {
				if (player != null && game.level != null && !(game.gui.screen() instanceof TitleScreen) && seconds > 5) {
					game.gui.setScreen(null);
					World.command(game, "tick unfreeze", "gamemode creative @p", "weather clear", "time set 6000", "gamerule advance_time false",
							"gamerule advance_weather false", "gamerule spawn_mobs false", "kill @e[type=!player]");
					this.nextLeg(game, now);
				}
			}
			case GOING -> {
				// The command is on its way to the server and back.
				if (seconds > 1) {
					game.gui.setScreen(null);
					player.getAbilities().flying = true;
					player.onUpdateAbilities();
					this.go(Step.SETTLING, now);
				}
			}
			case SETTLING -> {
				if (game.gui.screen() != null) {
					// The demo explains itself.
					game.gui.setScreen(null);
				}
				this.stay(player, this.legs.get(this.leg), 0);
				int loaded = game.level.getChunkSource().getLoadedChunksCount();
				boolean quiet = loaded == this.chunks && game.levelRenderer.hasRenderedAllSections();
				this.quietFrames = quiet ? this.quietFrames + 1 : 0;
				this.chunks = loaded;
				int expected = (DISTANCE * 2 + 1) * (DISTANCE * 2 + 1);
				if (seconds > this.toldAfter + 20) {
					this.toldAfter = seconds;
					say("Flight: still waiting for %s after %.0f s, %d chunks, %s", this.legs.get(this.leg).name, seconds, loaded,
							game.levelRenderer.hasRenderedAllSections() ? "all of them ready" : "not all of them ready");
				}
				if (this.quietFrames > 60 && (loaded >= expected * 3 / 4 && seconds > 2 || seconds > 60)) {
					say("Flight: %s, %d chunks after %.1f s", this.legs.get(this.leg).name, loaded, seconds);
					if (PREPARES) {
						this.nextLeg(game, now);
					} else if (this.legs.get(this.leg).rebuilds) {
						this.rebuild(game, now);
					} else {
						this.go(Step.WARMING_UP, now);
					}
				}
			}
			case WARMING_UP -> {
				this.stay(player, this.legs.get(this.leg), 0);
				if (seconds > 1.5) {
					this.frames = new Times();
					this.card = new Times();
					this.lastFrame = 0;
					PARTS.clear();
					if (this.work != null) {
						this.work.clear();
					}
					this.processorBefore = SYSTEM.getProcessCpuTime();
					this.threadBefore = THREADS.getCurrentThreadCpuTime();
					this.go(Step.MEASURING, now);
				}
			}
			case MEASURING -> {
				Leg leg = this.legs.get(this.leg);
				this.stay(player, leg, Math.min(seconds * SPEED, leg.length));
				if (this.work != null) {
					this.work.endFrame(this.lastFrame != 0);
				}
				if (this.lastFrame != 0) {
					this.frames.add(now - this.lastFrame);
					PARTS.endFrame(now - this.lastFrame);
					// It isn't measured in every frame.
					if (card != 0 && card != this.lastCard) {
						this.card.add(card);
						this.lastCard = card;
					}
				}
				this.lastFrame = now;
				if (seconds >= leg.seconds) {
					this.threadSeconds = (THREADS.getCurrentThreadCpuTime() - this.threadBefore) / (double) SECOND;
					this.processorSeconds = (SYSTEM.getProcessCpuTime() - this.processorBefore) / (double) SECOND;
					this.ended = System.currentTimeMillis();
					//? if >=26.4
					if (Hidden.IS_WANTED) {
						Hidden.ask(leg.name);
					}
					//? end
					this.go(Step.FINISHING, now);
				}
			}
			case REBUILDING -> {
				this.stay(player, this.legs.get(this.leg), 0);
				if (!game.levelRenderer.hasRenderedAllSections()) {
					this.quietSince = 0;
				} else if (this.quietSince == 0) {
					this.quietSince = now;
					this.workersThen = workers();
				} else if (now - this.quietSince > 0.7 * SECOND) {
					// While one part is built, the game finds out what can be seen behind it. Now nothing more has come.
					this.rebuilds.add(new Rebuild((this.quietSince - this.since) / (double) SECOND, this.workersThen - this.processorSeconds,
							game.levelRenderer.visibleSections().size()));
					if (this.rebuilds.size() < REBUILDS) {
						this.rebuild(game, now);
						return;
					}
					Map<String, Object> result = new LinkedHashMap<>();
					result.put("name", this.legs.get(this.leg).name);
					result.put("counts", false);
					result.put("rebuilds", this.rebuilds.subList(COLD_REBUILDS, REBUILDS));
					this.results.add(result);
					say("Flight: rebuilds %s", this.rebuilds);
					this.nextLeg(game, now);
				}
			}
			case FINISHING -> {
				Leg leg = this.legs.get(this.leg);
				this.stay(player, leg, leg.length);
				boolean quiet = game.levelRenderer.hasRenderedAllSections();
				if (this.quietFrames == 0 && quiet || seconds > 30) {
					Map<String, Object> result = new LinkedHashMap<>();
					result.put("name", leg.name);
					result.put("counts", leg.counts);
					result.put("seconds", leg.seconds);
					// The time of day in milliseconds, for flight.py, which watches the computer meanwhile.
					result.put("ended", this.ended);
					// How long this thread, which draws, has used the processor. Waiting doesn't count. The game's own number
					// for that leaves out handing over the commands, where some renderers do most of their work.
					result.put("thread_seconds", this.threadSeconds);
					// All threads together.
					result.put("processor_seconds", this.processorSeconds);
					// How long the last parts of the world took to appear after the flight was over.
					result.put("catch_up_ms", Math.round(seconds * 1000));
					result.put("frames", this.frames.all());
					result.put("card", this.card.all());
					if (Parts.ARE_WANTED) {
						result.put("parts", PARTS.tell());
						result.put("longest", PARTS.longest());
					}
					if (this.work != null) {
						result.putAll(this.work.tell());
					}
					this.results.add(result);
					say("Flight: %s, %d frames in %.1f s", leg.name, this.frames.count, leg.seconds);
					this.nextLeg(game, now);
				}
			}
			case DONE -> {
			}
		}
		this.lastFrame = this.step == Step.MEASURING ? this.lastFrame : 0;
	}

	private void rebuild(Minecraft game, long now) {
		this.processorSeconds = workers();
		this.quietSince = 0;
		game.levelExtractor.allChanged();
		this.go(Step.REBUILDING, now);
	}

	private void nextLeg(Minecraft game, long now) throws IOException {
		this.leg++;
		if (this.leg == this.legs.size()) {
			this.write(game);
			this.go(Step.DONE, now);
			game.stop();
			return;
		}
		Leg leg = this.legs.get(this.leg);
		World.command(game, "tp @p " + leg.x + " " + leg.y + " " + leg.z + " " + leg.yaw + " " + leg.pitch);
		this.go(Step.GOING, now);
	}

	/** Puts the player onto the way of a leg. */
	private void stay(LocalPlayer player, Leg leg, double way) {
		double angle = leg.yaw * Mth.DEG_TO_RAD;
		World.put(player, leg.x - Math.sin(angle) * way, leg.y, leg.z + Math.cos(angle) * way, leg.yaw, leg.pitch);
	}

	private void write(Minecraft game) throws IOException {
		Map<String, Object> all = World.graphics();
		all.put("window", List.of(game.getWindow().getWidth(), game.getWindow().getHeight()));
		all.put("distance", DISTANCE);
		all.put("speed", SPEED);
		all.put("legs", this.results);
		Files.writeString(Path.of(RESULT), new Gson().toJson(all));
	}
}
