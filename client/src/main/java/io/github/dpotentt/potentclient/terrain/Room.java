package io.github.dpotentt.potentclient.terrain;

import com.mojang.blaze3d.vertex.MeshData;
import io.github.dpotentt.potentclient.PotentClient;

/**
 * How much room the faces of a section really take, as one number. It has five bits for each of the lowest x, y and z and the highest
 * ones, in blocks from the one before the section on. {@code renderer/terrain/src/groups.rs} works them out.
 */
public final class Room {
	/** This bit isn't set if a model is so big that five bits aren't enough. */
	private static final int KNOWN = 1 << 30;
	public static final int UNKNOWN = 0;
	/** Contains nothing. The lowest numbers are as high as possible, and the highest ones as low as possible. */
	public static final int NOTHING = KNOWN | 0x7fff;

	private static volatile boolean isEnabled = true;

	private Room() {
	}

	/** It doesn't matter who has made the layer. */
	public static int of(MeshData mesh) {
		MesherLibrary library = isEnabled ? MesherLibrary.get() : null;
		if (library == null) {
			return UNKNOWN;
		}
		try {
			Layer layer = Layer.of(mesh);
			return library.room(layer.address(), layer.faces(), layer.shapes());
		} catch (RuntimeException e) {
			isEnabled = false;
			PotentClient.LOG.error("What is hidden is drawn from now on", e);
			return UNKNOWN;
		}
	}

	static boolean isKnown(int room) {
		return (room & KNOWN) != 0;
	}

	/** The lowest place along x (0), y (1) or z (2), in blocks from the corner of the section. */
	static int low(int room, int axis) {
		return (room >> 5 * axis & 31) - 1;
	}

	static int high(int room, int axis) {
		return (room >> 15 + 5 * axis & 31) - 1;
	}

	/** Enough room for both. */
	public static int unite(int a, int b) {
		if ((a & b & KNOWN) == 0) {
			return UNKNOWN;
		}
		int both = KNOWN;
		for (int shift = 0; shift < 30; shift += 5) {
			int first = a >> shift & 31, second = b >> shift & 31;
			both |= (shift < 15 ? Math.min(first, second) : Math.max(first, second)) << shift;
		}
		return both;
	}
}
