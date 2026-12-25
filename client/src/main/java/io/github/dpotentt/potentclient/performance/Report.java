package io.github.dpotentt.potentclient.performance;

import java.util.Locale;
import org.jspecify.annotations.Nullable;

/**
 * Everything about the last minute of playing.
 *
 * @param times   of all frames, in nanoseconds
 * @param card    how long the graphics card takes for a frame, in milliseconds, or 0 if it doesn't say
 * @param used    nothing for the first second
 * @param limit   the frame limit, or 0
 * @param refresh how often the screen shows something new in a second if the game waits for it, or 0
 */
public record Report(int[] times, Summary summary, double card, Load.@Nullable Second used, int limit, int refresh) {
	/** The game's own number for "unlimited". */
	static final int NO_LIMIT = 260;
	/** Fewer frames say nothing. */
	private static final int ENOUGH = 200;
	private static final double NEARLY = 0.94;
	private static final double BUSY = 0.85;

	/** What keeps the game from drawing more frames. */
	public enum Brake {
		/** Too little is known. */
		UNKNOWN,
		LIMIT, VSYNC, CARD, PROCESSOR,
		/** The two wait for each other in turns. */
		BOTH
	}

	public boolean isEnough() {
		return this.times.length >= ENOUGH;
	}

	public Brake brake() {
		double average = this.summary.average();
		if (!this.isEnough() || this.used == null) {
			return Brake.UNKNOWN;
		}
		if (this.limit > 0 && average >= this.limit * NEARLY) {
			return Brake.LIMIT;
		}
		if (this.refresh > 0 && average >= this.refresh * NEARLY && average <= this.refresh / NEARLY) {
			return Brake.VSYNC;
		}
		boolean card = this.card / (1000 / average) >= BUSY;
		boolean processor = this.used.drawing() >= BUSY;
		if (card == processor) {
			// If the card doesn't say anything, only the processor can be known.
			return this.card == 0 ? Brake.UNKNOWN : Brake.BOTH;
		}
		return card ? Brake.CARD : this.card == 0 ? Brake.UNKNOWN : Brake.PROCESSOR;
	}

	/** Numbers to compare or to send somebody, always in English. */
	public String text() {
		Summary all = this.summary;
		StringBuilder text = new StringBuilder();
		text.append(String.format(Locale.ROOT, "%d frames in %.1f s of playing%n", all.frames(), all.seconds()));
		text.append(String.format(Locale.ROOT, "%.0f FPS on average, 1%% low %.0f, 0.1%% low %.0f%n", all.average(),
				Summary.perSecond(all.slow()), Summary.perSecond(all.slowest())));
		text.append(String.format(Locale.ROOT, "Frame times: median %.2f ms, 95%% %.2f, 99%% %.2f, 99.9%% %.2f, longest %.1f, %d stutters%n",
				all.usual(), all.part95(), all.slow(), all.slowest(), all.longest(), all.stutters()));
		if (this.card > 0) {
			text.append(String.format(Locale.ROOT, "Graphics card: %.2f ms for a frame%n", this.card));
		}
		if (this.used != null) {
			text.append(String.format(Locale.ROOT, "Processor: %.0f%% of all cores, drawing thread %.0f%% busy%n",
					this.used.processor() * 100, this.used.drawing() * 100));
			text.append(String.format(Locale.ROOT, "Memory: up to %d of %d MB, %d ms of pauses for tidying up%n",
					this.used.memory() >> 20, Runtime.getRuntime().maxMemory() >> 20, this.used.tidying()));
		}
		text.append("Slowed down by: ").append(this.brake().name().toLowerCase(Locale.ROOT)).append('\n');
		return text.toString();
	}
}
