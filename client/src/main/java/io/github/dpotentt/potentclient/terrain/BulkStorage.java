package io.github.dpotentt.potentclient.terrain;

import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import java.nio.IntBuffer;
import java.util.function.Consumer;

/** One of the game's lists for the graphics card. The game fills them with one object after the other, and here, all goes at once. */
public interface BulkStorage {
	/** @param entries at least one */
	GpuBufferSlice potent$write(int entries, Consumer<IntBuffer> contents);
}
