package io.github.dpotentt.potentclient.flight;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;

/**
 * Whether the thread that draws has worked in a frame, or waited for a free processor, or for something else (the rest of the frame). It also
 * notes down which processor it was on, as many computers have fast and slow ones. Only Linux tells these things.
 */
final class Work {
	static final boolean IS_WANTED = System.getenv("POTENT_FLIGHT_WORK") != null;

	private final byte[] text = new byte[1024];
	private final RandomAccessFile times, state;
	private long[] frames = new long[3 << 14];
	private int count;
	private long worked, waited;

	Work() {
		try {
			// These belong to the thread that opens them.
			this.times = new RandomAccessFile("/proc/thread-self/schedstat", "r");
			this.state = new RandomAccessFile("/proc/thread-self/stat", "r");
		} catch (IOException e) {
			throw new IllegalStateException("Only Linux tells how long a thread waits", e);
		}
	}

	private String read(RandomAccessFile file) throws IOException {
		file.seek(0);
		return new String(this.text, 0, Math.max(file.read(this.text), 0), StandardCharsets.UTF_8);
	}

	/** A frame is over. */
	void endFrame(boolean counts) throws IOException {
		long worked = ManagementFactory.getThreadMXBean().getCurrentThreadCpuTime();
		long waited = Long.parseLong(this.read(this.times).split(" ")[1]);
		if (counts) {
			if (this.count + 3 > this.frames.length) {
				this.frames = Arrays.copyOf(this.frames, this.frames.length * 2);
			}
			this.frames[this.count++] = worked - this.worked;
			this.frames[this.count++] = waited - this.waited;
			// The name of the thread is in brackets and may have spaces. The processor is the 37th thing behind it.
			String state = this.read(this.state);
			this.frames[this.count++] = Long.parseLong(state.substring(state.lastIndexOf(')') + 2).split(" ")[36]);
		}
		this.worked = worked;
		this.waited = waited;
	}

	void clear() {
		this.count = 0;
	}

	/** Three numbers for each frame: worked and waited in nanoseconds, and the processor. */
	Map<String, Object> tell() {
		return Map.of("work", Arrays.copyOf(this.frames, this.count));
	}
}
