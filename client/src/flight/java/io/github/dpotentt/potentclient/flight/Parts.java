package io.github.dpotentt.potentclient.flight;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.stream.IntStream;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.util.profiling.metrics.MetricCategory;
import org.jspecify.annotations.Nullable;

/**
 * What the thread that draws does in each frame, and above all in the slowest ones. The game says by itself which part comes
 * next, and this listens. That takes time as well, so it only happens if somebody asks for it.
 */
final class Parts implements ProfilerFiller {
	static final boolean ARE_WANTED = System.getenv("POTENT_FLIGHT_PARTS") != null;
	private static final double MILLISECOND = 1e6;
	private static final int LONGEST = 12;

	/** A part of a frame, inside of others. */
	private static final class Part {
		private final String path;
		private final int number;
		private final Map<String, Part> inside = new LinkedHashMap<>();

		Part(String path, int number) {
			this.path = path;
			this.number = number;
		}
	}

	private record Open(Part part, long since) {
	}

	/** How long a part takes in the usual frame, on average in all of them, and in the slowest hundredth, in milliseconds. */
	private record Told(String part, double usual, double average, double slow) {
	}

	private final Part root = new Part("", 0);
	private final List<Part> all = new ArrayList<>(List.of(this.root));
	private final Deque<Open> open = new ArrayDeque<>();
	private final List<long[]> frames = new ArrayList<>();
	private long[] now = new long[64];

	/** A frame is over. Its whole time is the part without a name. */
	void endFrame(long nanoseconds) {
		this.now[0] = nanoseconds;
		this.frames.add(this.now.clone());
		Arrays.fill(this.now, 0);
	}

	void clear() {
		this.frames.clear();
		Arrays.fill(this.now, 0);
	}

	List<Told> tell() {
		List<long[]> slowest = this.frames.stream().sorted(Comparator.comparingLong((long[] frame) -> frame[0]).reversed())
				.limit(Math.max(1, this.frames.size() / 100)).toList();
		return this.all.stream().map(part -> new Told(part.path.isEmpty() ? "whole frame" : part.path, median(this.frames, part.number),
				average(this.frames, part.number), average(slowest, part.number))).toList();
	}

	/** What the longest frames consisted of: when they began, and what took more than a few tenths of a millisecond. */
	List<Map<String, Double>> longest() {
		List<Integer> longest = IntStream.range(0, this.frames.size()).boxed().sorted(Comparator.comparingLong((Integer i) -> this.frames.get(i)[0]).reversed())
				.limit(LONGEST).toList();
		return longest.stream().map(i -> {
			Map<String, Double> told = new LinkedHashMap<>();
			told.put("at", this.frames.subList(0, i).stream().mapToLong(frame -> frame[0]).sum() / 1e9);
			for (Part part : this.all) {
				double time = time(this.frames.get(i), part.number) / MILLISECOND;
				if (time > 0.3) {
					told.put(part.path.isEmpty() ? "whole frame" : part.path, time);
				}
			}
			return told;
		}).toList();
	}

	private static long time(long[] frame, int part) {
		return part < frame.length ? frame[part] : 0;
	}

	private static double median(List<long[]> frames, int part) {
		long[] times = frames.stream().mapToLong(frame -> time(frame, part)).sorted().toArray();
		return times.length == 0 ? 0 : times[times.length / 2] / MILLISECOND;
	}

	private static double average(List<long[]> frames, int part) {
		return IntStream.range(0, frames.size()).mapToLong(frame -> time(frames.get(frame), part)).average().orElse(0) / MILLISECOND;
	}

	@Override
	public void push(String name) {
		Part outside = this.open.isEmpty() ? this.root : this.open.peek().part;
		Part part = outside.inside.get(name);
		if (part == null) {
			part = new Part(outside.path.isEmpty() ? name : outside.path + " / " + name, this.all.size());
			outside.inside.put(name, part);
			this.all.add(part);
			if (part.number == this.now.length) {
				this.now = Arrays.copyOf(this.now, this.now.length * 2);
			}
		}
		this.open.push(new Open(part, System.nanoTime()));
	}

	@Override
	public void push(Supplier<String> name) {
		this.push(name.get());
	}

	@Override
	public void pop() {
		@Nullable Open last = this.open.poll();
		if (last != null) {
			this.now[last.part.number] += System.nanoTime() - last.since;
		}
	}

	@Override
	public void popPush(String name) {
		this.pop();
		this.push(name);
	}

	@Override
	public void popPush(Supplier<String> name) {
		this.pop();
		this.push(name.get());
	}

	@Override
	public void startTick() {
	}

	@Override
	public void endTick() {
	}

	@Override
	public void markForCharting(MetricCategory category) {
	}

	@Override
	public void incrementCounter(String name, int amount) {
	}

	@Override
	public void incrementCounter(Supplier<String> name, int amount) {
	}
}
