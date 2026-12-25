package io.github.dpotentt.potentclient.ui.draw;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class PictureTest {
	private static final int RED = 0xFFFF0000;
	private static final int BLUE = 0xFF0000FF;

	@Test
	void keepsItsPixelsInItsOwnSize() {
		int[] pixels = {RED, BLUE, 0, 0x80FFFFFF};
		assertArrayEquals(pixels, new Picture(2, 2, pixels).scaled(2));
	}

	@Test
	void growsWithoutBlurringWholeSteps() {
		int[] large = new Picture(2, 2, new int[] {RED, BLUE, BLUE, RED}).scaled(4);
		assertArrayEquals(new int[] {
			RED, RED, BLUE, BLUE,
			RED, RED, BLUE, BLUE,
			BLUE, BLUE, RED, RED,
			BLUE, BLUE, RED, RED}, large);
	}

	@Test
	void becomesTheAverageWhenItShrinks() {
		assertEquals(0xFF800080, new Picture(2, 2, new int[] {RED, BLUE, BLUE, RED}).scaled(1)[0]);
	}

	@Test
	void clearPixelsHaveNoColour() {
		// Half of it is clear, with a green that nobody should see.
		assertEquals(0x80FF0000, new Picture(2, 1, new int[] {RED, 0x0000FF00}).scaled(2)[0] & 0xFFFFFF | 0x80000000);
		int[] one = new Picture(2, 2, new int[] {RED, 0x0000FF00, RED, 0x0000FF00}).scaled(1);
		assertEquals(0x80FF0000, one[0]);
	}

	@Test
	void aWidePictureIsInTheMiddle() {
		int[] square = new Picture(4, 2, new int[] {RED, RED, RED, RED, RED, RED, RED, RED}).scaled(4);
		for (int x = 0; x < 4; x++) {
			assertEquals(0, square[x]);
			assertEquals(RED, square[4 + x]);
			assertEquals(RED, square[8 + x]);
			assertEquals(0, square[12 + x]);
		}
	}
}
