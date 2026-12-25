package io.github.dpotentt.potentclient;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.invoke.MethodHandle;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.BitSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Some processors have a few fast cores and many slow ones. While the game builds the world, its threads in the background take all of them, and
 * the thread that draws often ends up on a slow one, where a frame takes two to three times as long. So the work in the background stays on the slow
 * ones, and the thread that draws on the fast ones. All other threads may run everywhere, as before.
 *
 * <p>Java tells a thread that may only run on some processors that the computer has no others, and the threads that it starts may only run there as
 * well. So this has to wait until the game has made everything whose size depends on that number, such as the memory for building the world: with
 * less of it than threads that build, some parts of the world would never appear. And threads that got their place that way get all of them back.
 *
 * <p>Only for Intel's processors with Linux so far, because it says which ones are which.
 */
@SuppressWarnings("restricted")
public final class Cores {
	/** What the game and Java do in the background. Linux only knows the first 15 letters of a name. */
	private static final List<String> BACKGROUND = List.of("Worker-Main-", "IO-Worker-", "C1 Compiler", "C2 Compiler", "ZWorker", "ZDriver", "ZDirector", "ZStat",
			"ZUncommitter");
	private static final Path FAST = Path.of("/sys/devices/cpu_core/cpus"), SLOW = Path.of("/sys/devices/cpu_atom/cpus");
	private static final Path THREADS = Path.of("/proc/self/task");
	private static final String DRAWING = "Render thread";
	/** With fewer slow cores than this for each fast one, the world would take much longer to appear without the fast ones. */
	private static final int ENOUGH = 2;
	/** Linux takes any number of processors, in steps of 64. */
	private static final int WORDS = 16;

	private final MethodHandle where, move;
	private final BitSet fastOnes, slowOnes;
	private final MemorySegment fast, slow, all;
	/** The threads that were there at the last look, and whether they had the same name at the one before. */
	private Map<String, String> known = new HashMap<>();
	private final MemorySegment answer = mask(new BitSet());
	private int moved;

	private Cores(MethodHandle where, MethodHandle move, BitSet fast, BitSet slow, BitSet all) {
		this.where = where;
		this.move = move;
		this.fastOnes = fast;
		this.slowOnes = slow;
		this.fast = mask(fast);
		this.slow = mask(slow);
		this.all = mask(all);
	}

	/** Watches the threads from now on, if this computer has fast and slow cores. The game has to be ready. */
	public static void watch() {
		if (!Files.exists(FAST) || !Files.exists(SLOW)) {
			return;
		}
		Thread thread = new Thread(Cores::watchThreads, "Potent cores");
		thread.setDaemon(true);
		thread.setPriority(Thread.MIN_PRIORITY);
		thread.start();
	}

	private static void watchThreads() {
		try {
			BitSet fast = parse(Files.readString(FAST)), slow = parse(Files.readString(SLOW));
			Linker linker = Linker.nativeLinker();
			FunctionDescriptor function = FunctionDescriptor.of(JAVA_INT, JAVA_INT, JAVA_LONG, ADDRESS);
			BitSet all = new BitSet();
			all.or(fast);
			all.or(slow);
			Cores cores = new Cores(linker.downcallHandle(linker.defaultLookup().findOrThrow("sched_getaffinity"), function),
					linker.downcallHandle(linker.defaultLookup().findOrThrow("sched_setaffinity"), function), fast, slow, all);
			if (!isWorthIt(cores(fast), cores(slow)) || !cores.where(0).equals(all)) {
				// If the game may not run everywhere, somebody has already decided where it runs.
				return;
			}
			while (true) {
				int before = cores.moved;
				cores.look();
				if (before == 0 && cores.moved > 0) {
					PotentClient.LOG.info("Drawing gets the fast cores of this processor, and work in the background the slow ones");
				}
				Thread.sleep(1000);
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		} catch (Throwable e) {
			// The game works without this.
			PotentClient.LOG.warn("The work in the background can't be kept on certain cores", e);
		}
	}

	/** Reads Linux' way to write a list of processors, such as {@code 0-3,8}. */
	static BitSet parse(String list) {
		BitSet processors = new BitSet();
		for (String part : list.strip().split(",")) {
			if (!part.isEmpty()) {
				String[] ends = part.split("-");
				processors.set(Integer.parseInt(ends[0]), Integer.parseInt(ends[ends.length - 1]) + 1);
			}
		}
		return processors;
	}

	static boolean isWorthIt(int fast, int slow) {
		return fast > 0 && slow >= ENOUGH * fast;
	}

	/** A core that does two things at once counts as two processors for Linux. This is the number of cores. */
	private static int cores(BitSet processors) throws IOException {
		Set<BitSet> cores = new HashSet<>();
		for (int i = processors.nextSetBit(0); i >= 0; i = processors.nextSetBit(i + 1)) {
			cores.add(parse(Files.readString(Path.of("/sys/devices/system/cpu/cpu" + i + "/topology/thread_siblings_list"))));
		}
		return cores.size();
	}

	static boolean isBackground(String name) {
		return BACKGROUND.stream().anyMatch(name::startsWith);
	}

	private static MemorySegment mask(BitSet processors) {
		MemorySegment mask = Arena.global().allocate(JAVA_LONG, WORDS);
		long[] words = processors.toLongArray();
		for (int i = 0; i < Math.min(words.length, WORDS); i++) {
			mask.setAtIndex(JAVA_LONG, i, words[i]);
		}
		return mask;
	}

	/** Where a thread may run, or this one for 0. It has got that from the thread that has started it, and so on. */
	private BitSet where(int thread) throws Throwable {
		this.answer.fill((byte) 0);
		if ((int) this.where.invokeExact(thread, this.answer.byteSize(), this.answer) < 0) {
			return new BitSet();
		}
		return BitSet.valueOf(this.answer.toArray(JAVA_LONG));
	}

	/** Moves threads that have come since the last look. */
	private void look() throws Throwable {
		Map<String, String> now = new HashMap<>();
		try (DirectoryStream<Path> threads = Files.newDirectoryStream(THREADS)) {
			for (Path thread : threads) {
				String number = thread.getFileName().toString();
				String before = this.known.get(number);
				if (before != null && before.isEmpty()) {
					now.put(number, before);
					continue;
				}
				String name = name(thread);
				// A new thread has the name of the one that has started it for a moment, so the second look decides.
				boolean isKnown = name.equals(before);
				if (isKnown) {
					this.place(number, name);
				}
				now.put(number, isKnown ? "" : name);
			}
		}
		this.known = now;
	}

	private void place(String thread, String name) throws Throwable {
		if (isBackground(name)) {
			if (this.move(thread, this.slow)) {
				this.moved++;
			}
		} else if (name.equals(DRAWING)) {
			this.move(thread, this.fast);
		} else {
			BitSet place = this.where(Integer.parseInt(thread));
			if (place.equals(this.fastOnes) || place.equals(this.slowOnes)) {
				this.move(thread, this.all);
			}
		}
	}

	private boolean move(String thread, MemorySegment processors) throws Throwable {
		return (int) this.move.invokeExact(Integer.parseInt(thread), processors.byteSize(), processors) == 0;
	}

	private static String name(Path thread) throws IOException {
		try {
			return Files.readString(thread.resolve("comm")).strip();
		} catch (NoSuchFileException e) {
			// It has just ended.
			return "?";
		}
	}
}
