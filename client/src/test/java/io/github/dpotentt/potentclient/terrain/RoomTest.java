package io.github.dpotentt.potentclient.terrain;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class RoomTest {
	/** The corners of a box in the order x, y, z. */
	private static int room(int lowX, int lowY, int lowZ, int highX, int highY, int highZ) {
		return 1 << 30 | lowX | lowY << 5 | lowZ << 10 | highX << 15 | highY << 20 | highZ << 25;
	}

	@Test
	void takesTheOuterCornersOfBoth() {
		int one = room(1, 9, 3, 17, 12, 4), other = room(5, 2, 3, 31, 10, 16);
		int both = room(1, 2, 3, 31, 12, 16);
		assertEquals(both, Room.unite(one, other));
		assertEquals(both, Room.unite(other, one));
		assertEquals(one, Room.unite(one, one));
	}

	@Test
	void nothingChangesNothing() {
		int one = room(0, 9, 3, 17, 12, 31);
		assertEquals(one, Room.unite(Room.NOTHING, one));
		assertEquals(one, Room.unite(one, Room.NOTHING));
		assertEquals(Room.NOTHING, Room.unite(Room.NOTHING, Room.NOTHING));
	}

	@Test
	void whatIsUnknownStaysUnknown() {
		int one = room(1, 2, 3, 4, 5, 6);
		assertEquals(Room.UNKNOWN, Room.unite(one, Room.UNKNOWN));
		assertEquals(Room.UNKNOWN, Room.unite(Room.UNKNOWN, Room.NOTHING));
	}
}
