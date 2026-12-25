package io.github.dpotentt.potentclient.terrain;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class ViewTest {
	private static final int WHOLE = room(1, 1, 1, 17, 17, 17);

	private static int room(int lowX, int lowY, int lowZ, int highX, int highY, int highZ) {
		return 1 << 30 | lowX | lowY << 5 | lowZ << 10 | highX << 15 | highY << 20 | highZ << 25;
	}

	/** Like the game's: the far end has the depth 0. */
	private static Matrix4f projection(float height, float width) {
		return new Matrix4f().setPerspective((float) Math.toRadians(height), width, 2000, 0.05F, true);
	}

	@AfterEach
	void forget() {
		View.forget();
	}

	@Test
	void leavesOutWhatIsBeside() {
		// Looks to the north, where z gets smaller.
		View.look(projection(90, 1), new Matrix4f());
		assertTrue(View.contains(WHOLE, -8, -8, -100));
		assertTrue(View.contains(WHOLE, 80, -8, -100));
		assertFalse(View.contains(WHOLE, 101, -8, -100));
		assertFalse(View.contains(WHOLE, -8, 101, -100));
		assertFalse(View.contains(WHOLE, -117, -8, -100));
		assertFalse(View.contains(WHOLE, -8, -8, 20));
		// What is around the camera is always there.
		assertTrue(View.contains(WHOLE, -8, -8, -8));
		// The same section with only one block in its corner that is the farthest away.
		assertTrue(View.contains(WHOLE, 95, -8, -100));
		assertFalse(View.contains(room(16, 1, 1, 17, 17, 17), 95, -8, -100));
		assertTrue(View.contains(Room.UNKNOWN, 500, 0, -10));
	}

	@Test
	void knowsNothingWithoutAMatrix() {
		assertTrue(View.contains(WHOLE, 101, -8, -100));
	}

	/** Whatever ends up in the picture must never be left out. */
	@Test
	void neverLeavesOutTooMuch() {
		Random random = new Random(9);
		int seen = 0, left = 0;
		for (int turn = 0; turn < 300; turn++) {
			Matrix4f projection = projection(30 + random.nextFloat() * 80, 0.5F + random.nextFloat() * 2);
			// The picture shakes when the player walks, and swims in a portal.
			projection.translate(random.nextFloat() / 8, random.nextFloat() / 8, 0).rotateZ(random.nextFloat() / 4).rotateX(random.nextFloat() / 8);
			projection.scale(0.7F + random.nextFloat() / 2, 1, 1);
			Matrix4f rotation = new Matrix4f().rotateX(random.nextFloat() * 3 - 1.5F).rotateY(random.nextFloat() * 6.3F);
			View.look(projection, rotation);
			Matrix4f both = projection.mul(rotation, new Matrix4f());
			for (int i = 0; i < 1000; i++) {
				int[] low = new int[3], high = new int[3];
				for (int axis = 0; axis < 3; axis++) {
					low[axis] = random.nextInt(31);
					high[axis] = low[axis] + 1 + random.nextInt(31 - low[axis]);
				}
				float x = random.nextFloat() * 400 - 200, y = random.nextFloat() * 200 - 100, z = random.nextFloat() * 400 - 200;
				boolean isContained = View.contains(room(low[0], low[1], low[2], high[0], high[1], high[2]), x, y, z);
				left += isContained ? 0 : 1;
				boolean isSeen = false;
				for (int point = 0; point < 20 && !isSeen; point++) {
					Vector4f place = both.transform(new Vector4f(x + within(low[0], high[0], random), y + within(low[1], high[1], random),
							z + within(low[2], high[2], random), 1));
					isSeen = place.w > 0 && Math.abs(place.x) <= place.w && Math.abs(place.y) <= place.w;
				}
				seen += isSeen ? 1 : 0;
				assertTrue(isContained || !isSeen, "something was left out that can be seen");
			}
		}
		assertTrue(seen > 30_000 && left > 100_000, "there were enough of both: " + seen + ", " + left);
	}

	private static float within(int low, int high, Random random) {
		return low - 1 + (high - low) * (random.nextInt(3) == 0 ? random.nextInt(2) : random.nextFloat());
	}
}
