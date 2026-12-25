package io.github.dpotentt.potentclient.renderer;

import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import it.unimi.dsi.fastutil.ints.IntList;
import org.jspecify.annotations.Nullable;

/**
 * Tells our renderer which draws belong to the world, so that the graphics card can leave out what is hidden behind something else.
 * {@code renderer/core/src/culling.rs} explains how it does that.
 */
public final class TerrainCulling {
	private static @Nullable Commands commands;

	private TerrainCulling() {
	}

	/** @param where what is recorded from now on, or null if this renderer isn't used any more */
	static void offer(@Nullable Commands where) {
		commands = where;
	}

	/** Whether the game uses our renderer, and the graphics card can do this. */
	public static boolean isOffered() {
		return commands != null;
	}

	/**
	 * Has to come before the pass, when the game has written its lists.
	 *
	 * @param draws    a list for the graphics card
	 * @param solid    how many of the draws, at the beginning, can't be looked through
	 * @param sections what the draws belong to
	 * @param numbers  how many numbers there are about a section. The first three are its place
	 * @param boxes    how much room each of these sections really takes
	 */
	public static void prepare(GpuBufferSlice draws, int count, int solid, GpuBufferSlice sections, int numbers, IntList boxes) {
		if (commands != null) {
			commands.prepareTerrain(WgpuBuffer.handleOf(draws.buffer()), draws.offset(), count, solid, WgpuBuffer.handleOf(sections.buffer()),
					sections.offset(), numbers, boxes);
		}
	}

	/**
	 * Everything until {@link #end()} may be left out where it's hidden, and it may be drawn in several steps.
	 *
	 * @param solid whether it can't be looked through
	 */
	public static void begin(boolean solid, GpuBufferSlice projection, GpuBufferSlice view, GpuBufferSlice globals) {
		if (commands != null) {
			commands.beginTerrain(solid, projection, view, globals);
		}
	}

	public static void end() {
		if (commands != null) {
			commands.endTerrain();
		}
	}
}
