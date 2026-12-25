package io.github.dpotentt.potentclient.terrain;

import com.mojang.blaze3d.vertex.MeshData;
import java.nio.ByteBuffer;
import org.lwjgl.system.MemoryUtil;

/**
 * A finished layer of a section, as it goes to the graphics card: first the faces, and then the different shapes that they have.
 * Before Minecraft 26.4, there are only faces, and each of them has all of its four corners.
 *
 * @param address where it is in memory
 */
record Layer(long address, int faces, int shapes) {
	/** How many numbers a corner has in the older way, or 0 for the newer one. {@code renderer/terrain/src/corners.rs} knows them. */
	//? if >=26.4
	static final int CORNER = 0;
	//? elif >=26.1
	//- static final int CORNER = 7;
	//? else
	//- static final int CORNER = 8;
	//? end
	static final int FACE_BYTES = CORNER == 0 ? 32 : 4 * CORNER * Integer.BYTES;
	static final int SHAPE_BYTES = CORNER == 0 ? 128 : 0;
	/** Two triangles. */
	static final int INDICES = 6;

	static Layer of(MeshData mesh) {
		ByteBuffer bytes = mesh.vertexBuffer();
		int faces = mesh.drawState().indexCount() / INDICES;
		return new Layer(MemoryUtil.memAddress(bytes), faces, CORNER == 0 ? (bytes.remaining() - faces * FACE_BYTES) / 128 : 0);
	}
}
