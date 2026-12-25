package io.github.dpotentt.potentclient.ui.draw;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class HexagonTest {
	/** The background only draws the strips, so the line may not be anywhere else. */
	@Test
	void stripsHoldTheWholeLineOnce() {
		for (int pixels = 8; pixels < 400; pixels += pixels < 60 ? 1 : 23) {
			for (int line = 1; line <= 4; line++) {
				List<Area> strips = Hexagon.strips(pixels, line);
				Raster shape = Hexagon.line(pixels, line);
				for (int y = 0; y < pixels; y++) {
					for (int x = 0; x < pixels; x++) {
						int times = 0;
						for (Area strip : strips) {
							times += x >= strip.left() && x < strip.right() && y >= strip.top() && y < strip.bottom() ? 1 : 0;
						}
						assertTrue(times == 1 || times == 0 && shape.at(x, y) == 0,
								pixels + " pixels, line " + line + ": " + x + ", " + y + " is drawn " + times + " times");
					}
				}
			}
		}
	}

	@Test
	void stripsLeaveOutTheEmptyMiddle() {
		int drawn = Hexagon.strips(120, 1).stream().mapToInt(strip -> strip.width() * strip.height()).sum();
		assertTrue(drawn < 120 * 120 * 0.6, drawn + " of " + 120 * 120 + " pixels");
	}
}
