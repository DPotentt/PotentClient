//? file >=26.1
package io.github.dpotentt.potentclient.terrain;

import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import org.jspecify.annotations.Nullable;

/** One of the large buffers on the graphics card that have something of every section. */
public interface SectionBuffer {
	/** Says what is in there, see {@link SectionSheet#place}. */
	void potent$holds(int list);

	/** From now on, sections note down where they are in these two. */
	static void name(ChunkSectionLayer layer, Object faces, @Nullable Object order) {
		((SectionBuffer) faces).potent$holds(layer.ordinal());
		if (order != null) {
			((SectionBuffer) order).potent$holds(SectionSheet.LAYERS + layer.ordinal());
		}
	}
}
