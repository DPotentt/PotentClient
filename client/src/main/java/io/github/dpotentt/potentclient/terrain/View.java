package io.github.dpotentt.potentclient.terrain;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector4f;
import org.jspecify.annotations.Nullable;

/**
 * What of the world is in the picture. The game's list of visible sections is a bit too long, so that it needn't be made again whenever
 * the camera moves: it has everything that would be seen from some blocks further back. Only used by the thread that draws.
 */
public final class View {
	static final boolean IS_USED = Terrain.LISTS && Terrain.VIEW;
	/** In blocks. More than what numbers with 32 bits are wrong by. */
	private static final float MARGIN = 0.0625F;
	/** The left, right, lower and upper edge of the picture. */
	private static final int[] EDGES = {Matrix4fc.PLANE_NX, Matrix4fc.PLANE_PX, Matrix4fc.PLANE_NY, Matrix4fc.PLANE_PY};

	/** The matrix that was sent to the graphics card last, and where it is there. */
	private static final Matrix4f PROJECTION = new Matrix4f();
	private static @Nullable GpuBufferSlice place;

	/** For each edge, the direction into the picture, and how far the camera is on this side of it. */
	private static final float[] PLANES = new float[EDGES.length * 4];
	private static boolean isKnown;

	private View() {
	}

	/** A matrix is on its way to the graphics card. It has everything in it, even how the picture shakes while the player walks. */
	public static void note(Matrix4fc projection, GpuBufferSlice slice) {
		PROJECTION.set(projection);
		place = slice;
	}

	/** The world is drawn next. @param rotation how the camera is turned */
	public static void look(Matrix4fc rotation) {
		if (IS_USED && place != null && RenderSystem.getProjectionMatrixBuffer() == place) {
			look(PROJECTION, rotation);
		} else {
			forget();
		}
	}

	static void look(Matrix4fc projection, Matrix4fc rotation) {
		Matrix4f both = projection.mul(rotation, new Matrix4f());
		Vector4f plane = new Vector4f();
		for (int edge = 0; edge < EDGES.length; edge++) {
			both.frustumPlane(EDGES[edge], plane);
			PLANES[edge * 4] = plane.x;
			PLANES[edge * 4 + 1] = plane.y;
			PLANES[edge * 4 + 2] = plane.z;
			PLANES[edge * 4 + 3] = plane.w;
		}
		isKnown = true;
	}

	/** Everything could be in the picture. */
	static void forget() {
		isKnown = false;
	}

	/** Whether something could be in the picture that takes this {@link Room} in a section with its corner there, as seen from the camera. */
	static boolean contains(int room, float x, float y, float z) {
		if (!isKnown || !Room.isKnown(room)) {
			return true;
		}
		float west = x + Room.low(room, 0), down = y + Room.low(room, 1), north = z + Room.low(room, 2);
		float east = x + Room.high(room, 0), up = y + Room.high(room, 1), south = z + Room.high(room, 2);
		for (int at = 0; at < PLANES.length; at += 4) {
			float toEast = PLANES[at], toUp = PLANES[at + 1], toSouth = PLANES[at + 2];
			// The corner that is the farthest on the good side.
			float inside = toEast * (toEast > 0 ? east : west) + toUp * (toUp > 0 ? up : down) + toSouth * (toSouth > 0 ? south : north);
			if (inside + PLANES[at + 3] < -MARGIN) {
				return false;
			}
		}
		return true;
	}
}
