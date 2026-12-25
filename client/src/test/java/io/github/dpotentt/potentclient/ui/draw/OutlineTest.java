package io.github.dpotentt.potentclient.ui.draw;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class OutlineTest {
	@Test
	void readsLines() {
		assertArrayEquals(new float[] {5, 7, 14, 7}, Outline.lines("M5 7h9", 1).getFirst());
		// Numbers without spaces, pairs that repeat the last command, and two lines.
		List<float[]> lines = Outline.lines("M1,2 3-4.5.5 1l1 1zM0 0V3H-2v-1", 1);
		assertEquals(2, lines.size());
		assertArrayEquals(new float[] {1, 2, 3, -4.5f, 0.5f, 1, 1.5f, 2, 1, 2}, lines.get(0));
		assertArrayEquals(new float[] {0, 0, 0, 3, -2, 3, -2, 2}, lines.get(1));
	}

	@Test
	void curvesEndWhereTheySay() {
		for (String path : new String[] {"M2 3C4 5 6 7 8 9", "M2 3c1 1 2 2 6 6", "M2 3Q4 4 8 9", "M2 3A7 5 20 1 0 8 9", "M2 3C1 1 1 1 5 5s1 1 3 4"}) {
			float[] line = Outline.lines(path, 4).getFirst();
			assertEquals(2, line[0]);
			assertEquals(3, line[1]);
			assertEquals(8, line[line.length - 2], 1e-4, path);
			assertEquals(9, line[line.length - 1], 1e-4, path);
		}
	}

	@Test
	void arcsAreRound() {
		// Two halves of a circle around 12, 12.
		float[] line = Outline.lines("M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18z", 4).getFirst();
		boolean left = false;
		boolean right = false;
		for (int i = 0; i < line.length; i += 2) {
			assertEquals(9, Math.hypot(line[i] - 12, line[i + 1] - 12), 1e-3);
			left |= line[i] < 4;
			right |= line[i] > 20;
		}
		assertTrue(left && right);
	}

	@Test
	void coversWhatIsInside() {
		// A square from 2 to 6 on 8 pixels.
		Raster fill = new Raster(8, 8).fill(Outline.lines("M2 2H6V6H2z", 1), 1);
		assertEquals(1, fill.at(4, 4));
		assertEquals(1, fill.at(2, 2), 0.01);
		assertEquals(0, fill.at(1, 4), 0.01);
		assertEquals(0, fill.at(6, 6), 0.01);
		// A line that is two pixels thick, with round ends.
		Raster line = new Raster(12, 6).stroke(Outline.lines("M3 3H9", 1), 1, 2);
		assertEquals(1, line.at(5, 2));
		assertEquals(1, line.at(5, 3));
		assertEquals(0, line.at(5, 1));
		assertEquals(0, line.at(5, 4));
		assertTrue(line.at(2, 2) > 0.5 && line.at(2, 2) < 1);
		assertEquals(0, line.at(0, 2));
		// Half a pixel of it on each side.
		Raster between = new Raster(12, 6).stroke(Outline.lines("M3 3.5H9", 1), 1, 2);
		assertEquals(0.5, between.at(5, 2), 0.01);
		assertEquals(1, between.at(5, 3), 0.01);
		assertEquals(0.5, between.at(5, 4), 0.01);
	}

	@Test
	void namesWhatItCannotRead() {
		assertThrows(IllegalArgumentException.class, () -> Outline.lines("M1 2 X3", 1));
		assertThrows(IllegalArgumentException.class, () -> Outline.lines("M1", 1));
	}
}
