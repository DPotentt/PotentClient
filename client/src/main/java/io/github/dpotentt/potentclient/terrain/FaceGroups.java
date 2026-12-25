package io.github.dpotentt.potentclient.terrain;

import com.mojang.blaze3d.vertex.MeshData;
import io.github.dpotentt.potentclient.PotentClient;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.List;
//? if >=26.3
import net.minecraft.client.renderer.DynamicGpuData;
//? else
//- import com.mojang.blaze3d.buffers.GpuBufferSlice;
//- import com.mojang.blaze3d.systems.RenderPass;
//? end
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

/**
 * Where the faces of one section of the world are that look into the same direction. Those that look away from the player aren't
 * drawn. The other side, which puts them into this order, is {@code renderer/terrain/src/groups.rs}.
 */
public final class FaceGroups {
	/** For each group, how much of its direction leads to the east, up, and to the south. */
	private static final int[] EAST = {0, -1, -1, 0, 1, 1, 1, 0, -1, 0};
	private static final int[] UP = {-1, 0, 0, 0, 0, 0, 0, 0, 0, 1};
	private static final int[] SOUTH = {0, 0, -1, -1, -1, 0, 1, 1, 1, 0};
	/** The last group is for faces that look somewhere else. They are always drawn. */
	static final int OTHERS = EAST.length, COUNT = OTHERS + 1;
	/** When the game shakes the picture while the player walks or is hurt, the eyes are not exactly where the camera is. */
	private static final double MARGIN = 0.75;
	/** Fewer faces than this between two visible groups are drawn as well. One more draw would cost more. */
	static final int SMALL = Integer.getInteger("potent.terrain.small", 16);

	private static volatile boolean isEnabled = Terrain.GROUPS;

	/** The number of the first face behind each group. */
	private final int[] ends;
	/** Only from beyond this, along the group's direction, the front of any of its faces can be seen. */
	private final float[] limits;

	FaceGroups(int[] ends, float[] limits) {
		this.ends = ends;
		this.limits = limits;
	}

	/** In no order at all. */
	static FaceGroups none(int faces) {
		FaceGroups groups = new FaceGroups(new int[COUNT], new float[OTHERS]);
		groups.ends[OTHERS] = faces;
		return groups;
	}

	/** Writes the end of each group, and from where on the camera can see something of it. */
	void write(int[] numbers, int ends, int limits) {
		System.arraycopy(this.ends, 0, numbers, ends, COUNT);
		for (int group = 0; group < OTHERS; group++) {
			numbers[limits + group] = Float.floatToRawIntBits((float) (this.limits[group] - MARGIN));
		}
	}

	/** Works out how far a place is along the direction of each group. */
	static void look(double x, double y, double z, float[] along) {
		for (int group = 0; group < OTHERS; group++) {
			along[group] = (float) (EAST[group] * x + UP[group] * y + SOUTH[group] * z);
		}
	}

	private static FaceGroups read(long address) {
		FaceGroups groups = new FaceGroups(new int[COUNT], new float[OTHERS]);
		for (int group = 0; group < COUNT; group++) {
			groups.ends[group] = MemoryUtil.memGetInt(address + group * 4L);
		}
		for (int group = 0; group < OTHERS; group++) {
			groups.limits[group] = MemoryUtil.memGetFloat(address + (COUNT + group) * 4L);
		}
		return groups;
	}

	/**
	 * Puts the faces of a finished layer into groups. It doesn't matter who has made it.
	 *
	 * @return null if they stay as they are
	 */
	public static @Nullable FaceGroups sort(MeshData mesh) {
		MesherLibrary library = isEnabled ? MesherLibrary.get() : null;
		if (library == null) {
			return null;
		}
		try (MemoryStack stack = MemoryStack.stackPush()) {
			long groups = stack.nmalloc(4, (COUNT + OTHERS) * 4);
			Layer layer = Layer.of(mesh);
			library.group(layer.address(), layer.faces(), layer.shapes(), groups);
			return read(groups);
		} catch (RuntimeException e) {
			isEnabled = false;
			PotentClient.LOG.error("Faces that nobody sees are drawn from now on", e);
			return null;
		}
	}

	/**
	 * Adds what can be seen from there.
	 *
	 * @param x   relative to the section's corner
	 * @param all what the game would draw: every face
	 */
	public void draw(double x, double y, double z, DynamicGpuData.IndexedDraw all, List<DynamicGpuData.IndexedDraw> draws) {
		int first = -1, end = 0;
		for (int group = 0, start = 0; group < COUNT; start = this.ends[group++]) {
			if (start == this.ends[group] || group != OTHERS && EAST[group] * x + UP[group] * y + SOUTH[group] * z <= this.limits[group] - MARGIN) {
				continue;
			}
			if (first >= 0 && start - end >= SMALL) {
				draws.add(part(all, first, end));
				first = -1;
			}
			if (first < 0) {
				first = start;
			}
			end = this.ends[group];
		}
		if (first >= 0) {
			draws.add(part(all, first, end));
		} else if (draws.isEmpty()) {
			// The game can't deal with a list that stays empty.
			draws.add(part(all, 0, 0));
		}
	}

	/**
	 * Does the same for {@link DrawLists}, with the numbers that {@link #write} has written.
	 *
	 * @param along      where the camera is, from {@link #look}
	 * @param firstIndex where the order of the faces begins
	 * @param corner     the number of the first corner, if faces have all of theirs, or 0
	 * @param info       the number of the section in the list with their places
	 * @return whether anything can be seen
	 */
	static boolean draw(int[] numbers, int ends, int limits, float[] along, int firstIndex, int corner, int info,
			IntArrayList draws) {
		int first = -1, end = 0;
		for (int group = 0, start = 0; group < COUNT; group++) {
			int next = numbers[ends + group];
			if (start != next && (group == OTHERS || along[group] > Float.intBitsToFloat(numbers[limits + group]))) {
				if (first >= 0 && start - end >= SMALL) {
					add(draws, first, end, firstIndex, corner, info);
					first = -1;
				}
				if (first < 0) {
					first = start;
				}
				end = next;
			}
			start = next;
		}
		if (first < 0) {
			return false;
		}
		add(draws, first, end, firstIndex, corner, info);
		return true;
	}

	/** The five numbers that the graphics card wants for a draw. */
	private static void add(IntArrayList draws, int first, int end, int firstIndex, int corner, int info) {
		draws.add((end - first) * Layer.INDICES);
		draws.add(1);
		draws.add(firstIndex + first * Layer.INDICES);
		draws.add(corner);
		draws.add(info);
	}

	private static DynamicGpuData.IndexedDraw part(DynamicGpuData.IndexedDraw all, int first, int end) {
		//? if >=26.3
		return new DynamicGpuData.IndexedDraw((end - first) * Layer.INDICES, all.instanceCount(), all.firstIndex() + first * Layer.INDICES,
				all.baseVertex(), all.baseInstance());
		//? else
		//- return new RenderPass.Draw<>(all.slot(), all.vertexBuffer(), all.indexBuffer(), all.indexType(), all.firstIndex() + first * Layer.INDICES,
		//- 		(end - first) * Layer.INDICES, all.baseVertex(), all.uniformUploaderConsumer());
		//? end
	}
}
