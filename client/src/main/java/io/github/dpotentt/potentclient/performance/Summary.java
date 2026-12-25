package io.github.dpotentt.potentclient.performance;

import java.util.Arrays;

/**
 * What a number of frames say. All times are in milliseconds.
 *
 * @param seconds  how long they took together
 * @param usual    half of them were faster than that
 * @param slow     99 of 100 were faster than that, which makes the "1% low"
 * @param slowest  999 of 1,000 were faster than that, which makes the "0.1% low"
 * @param stutters how many of them took much longer than the ones around them
 */
public record Summary(int frames, double seconds, double usual, double part95, double slow, double slowest, double longest, int stutters) {
	/** A frame that is a stutter takes this much longer than usual, */
	private static final double TIMES_LONGER = 2;
	/** and at least this many milliseconds longer. Nobody sees less. */
	private static final double MILLIS_LONGER = 8;
	private static final int AROUND = 50;

	/** @param times in nanoseconds, in their order */
	public static Summary of(int[] times) {
		if (times.length == 0) {
			return new Summary(0, 0, 0, 0, 0, 0, 0, 0);
		}
		long all = 0;
		for (int time : times) {
			all += time;
		}
		int[] sorted = times.clone();
		Arrays.sort(sorted);
		return new Summary(times.length, all / 1e9, part(sorted, 0.5) / 1e6, part(sorted, 0.95) / 1e6, part(sorted, 0.99) / 1e6,
				part(sorted, 0.999) / 1e6, sorted[sorted.length - 1] / 1e6, stutters(times));
	}

	/** @return the time that this part of all frames, from 0 to 1, took at most */
	static int part(int[] sorted, double part) {
		return sorted[Math.clamp((int) Math.ceil(sorted.length * part) - 1, 0, sorted.length - 1)];
	}

	private static int stutters(int[] times) {
		int found = 0;
		int[] around = new int[AROUND];
		for (int start = 0; start < times.length; start += AROUND) {
			int length = Math.min(AROUND, times.length - start);
			System.arraycopy(times, start, around, 0, length);
			Arrays.sort(around, 0, length);
			double usual = around[length / 2] / 1e6;
			for (int i = length - 1; i >= 0 && around[i] / 1e6 > stutter(usual); i--) {
				found++;
			}
		}
		return found;
	}

	/** @return how long a frame has to take to be a stutter if the others take this long */
	public static double stutter(double usual) {
		return Math.max(usual * TIMES_LONGER, usual + MILLIS_LONGER);
	}

	/** @return frames in a second over the whole time */
	public double average() {
		return this.seconds == 0 ? 0 : this.frames / this.seconds;
	}

	/** @return how many frames in a second there would be if every one took that long */
	public static double perSecond(double millis) {
		return millis <= 0 ? 0 : 1000 / millis;
	}
}
