package io.github.dpotentt.potentclient.performance;

import com.sun.management.OperatingSystemMXBean;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * What the game uses besides the time for its frames. A thread of its own looks once a second, so that no frame has to wait
 * for the answers.
 */
public final class Load {
	private static final int KEPT = 60;

	/**
	 * One second.
	 *
	 * @param processor how much of the whole processor the game used, from 0 to 1
	 * @param drawing   how much of this second the thread that draws was busy, from 0 to 1
	 * @param memory    bytes in use, which goes up and down as Java tidies up
	 * @param tidying   milliseconds for which everything had to wait while Java tidied up
	 */
	public record Second(double processor, double drawing, long memory, long tidying) {
	}

	private final OperatingSystemMXBean system = ManagementFactory.getPlatformMXBean(OperatingSystemMXBean.class);
	private final ThreadMXBean threads = ManagementFactory.getThreadMXBean();
	/** Some of Java's collectors also tell how long they worked beside the game, which nobody had to wait for. */
	private final List<GarbageCollectorMXBean> collectors = ManagementFactory.getGarbageCollectorMXBeans().stream()
			.filter(one -> !one.getName().contains("Cycles") && !one.getName().contains("Concurrent"))
			.toList();
	private final Deque<Second> seconds = new ArrayDeque<>();
	private final long drawingThread;
	/** Whether somebody has been playing since the last look. */
	private volatile boolean playing;

	/** Only on the thread that draws. */
	Load() {
		this.drawingThread = Thread.currentThread().threadId();
		Thread thread = new Thread(this::watch, "Potent Client: performance");
		thread.setDaemon(true);
		thread.setPriority(Thread.MIN_PRIORITY);
		thread.start();
	}

	void playing(boolean playing) {
		if (this.playing != playing) {
			this.playing = playing;
		}
	}

	private void watch() {
		Now before = this.now();
		while (true) {
			try {
				Thread.sleep(1000);
			} catch (InterruptedException e) {
				return;
			}
			boolean played = this.playing;
			Now now = this.now();
			if (played) {
				double passed = now.time - before.time;
				Runtime java = Runtime.getRuntime();
				this.add(new Second(
						Math.clamp((now.processor - before.processor) / passed / java.availableProcessors(), 0, 1),
						Math.clamp((now.drawing - before.drawing) / passed, 0, 1),
						java.totalMemory() - java.freeMemory(), now.tidying - before.tidying));
			}
			before = now;
		}
	}

	private record Now(long time, long processor, long drawing, long tidying) {
	}

	private Now now() {
		return new Now(System.nanoTime(), this.system.getProcessCpuTime(), this.threads.getThreadCpuTime(this.drawingThread),
				this.collectors.stream().mapToLong(GarbageCollectorMXBean::getCollectionTime).sum());
	}

	private synchronized void add(Second second) {
		if (this.seconds.size() == KEPT) {
			this.seconds.removeFirst();
		}
		this.seconds.add(second);
	}

	/** @return the newest seconds that somebody was playing in, or nothing before the first one */
	synchronized @Nullable Second average(int newest) {
		List<Second> wanted = this.seconds.stream().skip(Math.max(0, this.seconds.size() - newest)).toList();
		if (wanted.isEmpty()) {
			return null;
		}
		return new Second(wanted.stream().mapToDouble(Second::processor).average().orElse(0),
				wanted.stream().mapToDouble(Second::drawing).average().orElse(0),
				wanted.stream().mapToLong(Second::memory).max().orElse(0),
				wanted.stream().mapToLong(Second::tidying).sum());
	}
}
