package io.github.dpotentt.potentclient.performance;

import java.util.Arrays;

/**
 * How long the last frames took, as far as somebody was playing: menus and loading screens don't count. Noting one down is
 * reading the clock and writing one number, so this is always on. Only the thread that draws may call this.
 */
public final class FrameTimes {
	/** Enough for a minute at 1,000 FPS. */
	private static final int ROOM = 1 << 16;

	private final int[] times;
	private int next;
	private int count;
	private long last;
	private boolean played;

	public FrameTimes() {
		this(ROOM);
	}

	/** @param room how many frames to keep, a power of two */
	FrameTimes(int room) {
		this.times = new int[room];
	}

	/** Called before every frame. The one before only counts if somebody was playing before and after it. */
	void frame(long now, boolean playing) {
		if (playing && this.played) {
			this.times[this.next] = (int) Math.min(now - this.last, Integer.MAX_VALUE);
			this.next = this.next + 1 & this.times.length - 1;
			this.count = Math.min(this.count + 1, this.times.length);
		}
		this.last = now;
		this.played = playing;
	}

	public int count() {
		return this.count;
	}

	/** @param back 0 for the newest one, up to {@link #count()} - 1 */
	public int nanos(int back) {
		return this.times[this.next - 1 - back & this.times.length - 1];
	}

	/** @return the newest ones, the oldest of them first, but not more than that many and not longer ago than that */
	public int[] newest(int most, long nanos) {
		int wanted = Math.min(most, this.count);
		long together = 0;
		int found = 0;
		while (found < wanted && together < nanos) {
			together += this.nanos(found++);
		}
		int[] newest = new int[found];
		for (int i = 0; i < found; i++) {
			newest[i] = this.nanos(found - 1 - i);
		}
		return newest;
	}

	/** @return how many frames in a second there would be if all were like the slowest of 100, or 0 if there are too few */
	public int slowest(int frames) {
		int[] sorted = this.newest(frames, Long.MAX_VALUE);
		if (sorted.length < 100) {
			return 0;
		}
		Arrays.sort(sorted);
		return (int) Math.round(1e9 / Summary.part(sorted, 0.99));
	}

	void clear() {
		this.count = 0;
		this.played = false;
	}
}
