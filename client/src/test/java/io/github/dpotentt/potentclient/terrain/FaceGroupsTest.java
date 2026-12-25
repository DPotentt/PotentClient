package io.github.dpotentt.potentclient.terrain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

//? if <=26.2
//- import com.mojang.blaze3d.buffers.GpuBufferSlice;
//- import com.mojang.blaze3d.systems.RenderPass;
//? end
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
//? if >=26.3
import net.minecraft.client.renderer.DynamicGpuData;
//? end
import org.junit.jupiter.api.Test;

class FaceGroupsTest {
	private static final float NONE = Float.POSITIVE_INFINITY;
	/** 100 faces look down, west, north, east, south, up and somewhere else. Their planes go through the middle of the section. */
	private static final FaceGroups WHOLE = new FaceGroups(new int[] {100, 200, 200, 300, 300, 400, 400, 500, 500, 600, 700},
			new float[] {-8, -8, NONE, -8, NONE, 8, NONE, 8, NONE, 8});

	/** A draw of so many faces, with 5 as its corner and 7 as its section. */
	private static DynamicGpuData.IndexedDraw some(int faces, int firstIndex) {
		//? if >=26.3
		return new DynamicGpuData.IndexedDraw(faces * 6, 1, firstIndex, 5, 7);
		//? elif >=26.1
		//- return new RenderPass.Draw<>(0, null, null, null, firstIndex, faces * 6, 5, null);
		//? else
		//- return new RenderPass.Draw<>(0, null, null, null, firstIndex, faces * 6, null);
		//? end
	}

	/** Which faces are drawn, as "first to end". */
	private static List<String> drawn(FaceGroups groups, double x, double y, double z) {
		List<DynamicGpuData.IndexedDraw> draws = new ArrayList<>();
		// The game's own draw for this section begins with the 1000th face.
		groups.draw(x, y, z, some(700, 1000 * 6), draws);
		return draws.stream().map(draw -> {
			//? if >=26.3
			assertEquals(List.of(1, 5, 7), List.of(draw.instanceCount(), draw.baseVertex(), draw.baseInstance()));
			//? end
			int first = draw.firstIndex() / 6 - 1000;
			return first + " to " + (first + draw.indexCount() / 6);
		}).toList();
	}

	@Test
	void drawsWhatLooksTowardsThePlayer() {
		// From above in the south-east: east, south, up and the others.
		assertEquals(List.of("300 to 700"), drawn(WHOLE, 40, 40, 40));
		// From below in the north-west: down, west, north, and the others.
		assertEquals(List.of("0 to 300", "600 to 700"), drawn(WHOLE, -40, -40, -40));
		// From above in the north-west.
		assertEquals(List.of("100 to 300", "500 to 700"), drawn(WHOLE, -40, 40, -40));
	}

	@Test
	void drawsEverythingFromWithin() {
		// The eyes aren't exactly where the camera is, so nothing is left out here.
		assertEquals(List.of("0 to 700"), drawn(WHOLE, 8, 8, 8));
		assertEquals(List.of("0 to 700"), drawn(WHOLE, 8.5, 7.5, 8.5));
	}

	@Test
	void leavesNoSmallGaps() {
		FaceGroups groups = new FaceGroups(new int[] {100, 100, 100, 100, 100, 110, 110, 110, 110, 210, 210},
				new float[] {-8, NONE, NONE, NONE, NONE, 8, NONE, NONE, NONE, 8});
		// Ten faces look to the east. Another draw would cost more than they do.
		assertEquals(List.of("0 to 210"), drawn(groups, -40, 8, 0));
		assertEquals(List.of("110 to 210"), drawn(groups, -40, 40, 0));
	}

	@Test
	void drawsNothingIfNothingCanBeSeen() {
		FaceGroups groups = new FaceGroups(new int[] {0, 0, 0, 0, 0, 0, 0, 0, 0, 50, 50}, new float[] {NONE, NONE, NONE, NONE, NONE, NONE, NONE, NONE, NONE, 3});
		// The game can't deal with a list that stays empty.
		assertEquals(List.of("0 to 0"), drawn(groups, 8, 1, 8));
		assertEquals(List.of("0 to 50"), drawn(groups, 8, 4, 8));
		List<DynamicGpuData.IndexedDraw> draws = new ArrayList<>();
		DynamicGpuData.IndexedDraw other = some(1, 0);
		draws.add(other);
		groups.draw(8, 1, 8, other, draws);
		assertEquals(List.of(other), draws);
	}

	@Test
	void bothWaysDrawTheSame() {
		Random random = new Random(3);
		int something = 0;
		for (int turn = 0; turn < 20_000; turn++) {
			int[] ends = new int[FaceGroups.COUNT];
			float[] limits = new float[FaceGroups.OTHERS];
			for (int group = 0, end = 0; group < ends.length; group++) {
				int faces = random.nextInt(3) == 0 ? 0 : random.nextInt(40);
				ends[group] = end += faces;
				if (group < limits.length) {
					limits[group] = faces == 0 ? NONE : random.nextInt(65) - 32;
				}
			}
			FaceGroups groups = new FaceGroups(ends, limits);
			double x = random.nextDouble() * 80 - 32, y = random.nextDouble() * 80 - 32, z = random.nextDouble() * 80 - 32;
			List<DynamicGpuData.IndexedDraw> expected = new ArrayList<>();
			groups.draw(x, y, z, some(ends[ends.length - 1], 600), expected);
			expected.removeIf(draw -> draw.indexCount() == 0);

			int[] numbers = new int[50];
			groups.write(numbers, 7, 7 + FaceGroups.COUNT);
			float[] along = new float[FaceGroups.OTHERS];
			FaceGroups.look(x, y, z, along);
			IntArrayList draws = new IntArrayList();
			boolean isVisible = FaceGroups.draw(numbers, 7, 7 + FaceGroups.COUNT, along, 600, 5, 7, draws);
			List<DynamicGpuData.IndexedDraw> found = new ArrayList<>();
			for (int i = 0; i < draws.size(); i += 5) {
				found.add(some(draws.getInt(i) / 6, draws.getInt(i + 2)));
				assertEquals(List.of(1, 5, 7), List.of(draws.getInt(i + 1), draws.getInt(i + 3), draws.getInt(i + 4)));
			}
			assertEquals(expected, found);
			assertEquals(!expected.isEmpty(), isVisible);
			something += found.size();
		}
		assertTrue(something > 20_000, "there was enough to compare");
	}
}
