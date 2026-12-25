package io.github.dpotentt.potentclient.hud;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class SpotTest {
	private static final HudSize SIZE = new HudSize(60, 20);

	@Test
	void keepsItsDistanceInEveryWindow() {
		// 6 from the right and 4 from the bottom.
		Spot corner = Spot.at(Anchor.TOP_LEFT, 0, 0).movedTo(new HudBox(414, 246, 60, 20), 480, 270);
		assertEquals(Anchor.BOTTOM_RIGHT, corner.anchor());
		assertEquals(new HudBox(254, 216, 60, 20), corner.box(SIZE, 320, 240));
		assertEquals(new HudBox(3774, 2136, 60, 20), corner.box(SIZE, 3840, 2160));

		Spot middle = Spot.at(Anchor.TOP_LEFT, 0, 0).movedTo(new HudBox(220, 130, 60, 20), 480, 270);
		assertEquals(Anchor.CENTER, middle.anchor());
		assertEquals(new HudBox(140, 115, 60, 20), middle.box(SIZE, 320, 240));
	}

	@Test
	void staysWhereItWasDropped() {
		for (float left = 0; left <= 420; left += 17.5f) {
			for (float top = 0; top <= 250; top += 12.25f) {
				HudBox box = new HudBox(left, top, 60, 20);
				HudBox again = Spot.at(Anchor.RIGHT, 5, 5).movedTo(box, 480, 270).box(SIZE, 480, 270);
				assertEquals(left, again.left(), 0.01f);
				assertEquals(top, again.top(), 0.01f);
			}
		}
	}

	@Test
	void everyAnchorIsTheClosestToItsOwnPlace() {
		for (Anchor anchor : Anchor.values()) {
			HudBox box = Spot.at(anchor, 0, 0).box(SIZE, 480, 270);
			assertEquals(anchor, Anchor.nearest(box, 480, 270));
		}
	}

	@Test
	void canAlwaysBeSeen() {
		Spot far = Spot.at(Anchor.TOP_LEFT, 2000, -300);
		assertEquals(new HudBox(260, 0, 60, 20), far.box(SIZE, 320, 240));
		// Larger than the window: at least its beginning is there.
		HudBox large = Spot.at(Anchor.BOTTOM_RIGHT, 0, 0).scaled(3).box(new HudSize(200, 100), 320, 240);
		assertEquals(new HudBox(0, 0, 600, 300), large);
	}

	@Test
	void growsAwayFromItsAnchor() {
		HudBox box = Spot.at(Anchor.BOTTOM_RIGHT, -4, -4).scaled(2).box(SIZE, 480, 270);
		assertEquals(new HudBox(356, 226, 120, 40), box);
	}

	@Test
	void hasASmallestAndALargestSize() {
		Spot spot = Spot.at(Anchor.TOP, 0, 0);
		assertEquals(Spot.SMALLEST, spot.scaled(0.01f).scale());
		assertEquals(Spot.LARGEST, spot.scaled(99).scale());
		assertEquals(1.35f, spot.scaled(1.35f).scale());
	}

	@Test
	void doesNotTakeNonsenseFromAFile() {
		assertNull(Spot.checked(null));
		for (Spot broken : List.of(
				new Spot(null, 0, 0, 1, true),
				new Spot(Anchor.TOP, Float.NaN, 0, 1, true),
				new Spot(Anchor.TOP, 0, Float.POSITIVE_INFINITY, 1, true),
				new Spot(Anchor.TOP, 0, 0, 0, true),
				new Spot(Anchor.TOP, 0, 0, -1, true),
				new Spot(Anchor.TOP, 0, 0, Float.NaN, true))) {
			assertNull(Spot.checked(broken), broken.toString());
		}
		Spot huge = Spot.checked(new Spot(Anchor.TOP, 0, 0, 1e9f, false));
		assertNotNull(huge);
		assertEquals(Spot.LARGEST, huge.scale());
		assertTrue(!huge.visible());
	}
}
