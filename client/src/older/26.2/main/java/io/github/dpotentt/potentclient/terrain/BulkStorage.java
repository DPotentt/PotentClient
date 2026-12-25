package io.github.dpotentt.potentclient.terrain;

import com.mojang.blaze3d.buffers.GpuBufferSlice;

/** The game's list with the places of sections for the graphics card. The game makes some objects for each of them, and here, all go at once. */
public interface BulkStorage {
	/** Writes one after the other. */
	interface Contents {
		/** @param address where to write in memory, for the first one */
		void write(long address, int bytesPerEntry);
	}

	/** Where they are: the first one has the number {@code first}. There may be more after the last one. */
	record Written(GpuBufferSlice[] entries, int first) {
	}

	/** @param entries at least one */
	Written potent$write(int entries, Contents contents);
}
