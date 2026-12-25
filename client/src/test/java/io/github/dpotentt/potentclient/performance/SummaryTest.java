package io.github.dpotentt.potentclient.performance;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class SummaryTest {
	private static final int MILLI = 1_000_000;

	@Test
	void slowFramesAreFound() {
		// 1,000 frames of 5 ms, but ten of them take 20 ms and one 50 ms.
		int[] times = IntStream.range(0, 1000).map(i -> (i == 500 ? 50 : i % 100 == 7 ? 20 : 5) * MILLI).toArray();
		Summary summary = Summary.of(times);
		assertEquals(1000, summary.frames());
		assertEquals(5.195, summary.seconds(), 1e-9);
		assertEquals(1000 / 5.195, summary.average(), 1e-6);
		assertEquals(5, summary.usual());
		assertEquals(5, summary.part95());
		assertEquals(20, summary.slow());
		assertEquals(20, summary.slowest());
		assertEquals(50, summary.longest());
		assertEquals(11, summary.stutters());
		assertEquals(50, Summary.perSecond(summary.slow()));
	}

	@Test
	void nothingIsNoProblem() {
		assertEquals(0, Summary.of(new int[0]).average());
		assertEquals(0, Summary.of(new int[0]).stutters());
	}

	@Test
	void onlyPlayingCounts() {
		FrameTimes frames = new FrameTimes(8);
		frames.frame(100, false);
		frames.frame(200, true);
		assertEquals(0, frames.count(), "the frame began in a menu");
		frames.frame(230, true);
		frames.frame(270, true);
		frames.frame(900, false);
		frames.frame(5000, true);
		frames.frame(5050, true);
		assertArrayEquals(new int[] {30, 40, 50}, frames.newest(100, 1000));
		assertArrayEquals(new int[] {40, 50}, frames.newest(2, 1000));
		assertArrayEquals(new int[] {50}, frames.newest(100, 50));
	}

	@Test
	void theOldestMakeRoom() {
		FrameTimes frames = new FrameTimes(4);
		long now = 0;
		for (int time = 0; time <= 6; time++) {
			frames.frame(now += time, true);
		}
		assertEquals(4, frames.count());
		assertArrayEquals(new int[] {3, 4, 5, 6}, frames.newest(100, 1000));
		assertEquals(0, frames.slowest(100), "too few to say");
	}

	private static Report report(double fps, double card, double drawing, int limit, int refresh) {
		int[] times = IntStream.range(0, 1000).map(i -> (int) (1e9 / fps)).toArray();
		return new Report(times, Summary.of(times), card, new Load.Second(0.2, drawing, 1L << 30, 0), limit, refresh);
	}

	@Test
	void whatSlowsItDown() {
		assertEquals(Report.Brake.LIMIT, report(119, 2, 0.5, 120, 0).brake());
		assertEquals(Report.Brake.VSYNC, report(60, 2, 0.5, 0, 60).brake());
		assertEquals(Report.Brake.CARD, report(100, 9.8, 0.5, 0, 0).brake());
		assertEquals(Report.Brake.PROCESSOR, report(100, 4, 0.97, 120, 0).brake());
		assertEquals(Report.Brake.BOTH, report(100, 4, 0.6, 0, 0).brake());
		assertEquals(Report.Brake.UNKNOWN, report(100, 0, 0.97, 0, 0).brake());
	}
}
