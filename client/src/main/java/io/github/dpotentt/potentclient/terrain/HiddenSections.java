package io.github.dpotentt.potentclient.terrain;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import io.github.dpotentt.potentclient.renderer.TerrainCulling;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.List;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import org.jspecify.annotations.Nullable;

/**
 * Collects what our renderer has to know so that the graphics card can leave out sections that are hidden behind others. Only used by
 * the thread that draws.
 */
public final class HiddenSections {
	/** The bytes of a draw in the game's lists. */
	private static final int DRAW = 20;

	/** For each section and layer in the list, how much room it takes. */
	static final IntArrayList ROOMS = new IntArrayList();
	/** What the renderer knows about. */
	private static @Nullable ChunkSectionsToRender prepared;

	private HiddenSections() {
	}

	public static boolean areLeftOut() {
		return Terrain.CULLING && TerrainCulling.isOffered();
	}

	/** There will be new lists. */
	public static void begin() {
		ROOMS.clear();
		prepared = null;
	}

	/** A layer of a section is in the list now. */
	public static void add(int room) {
		ROOMS.add(room);
	}

	/** The lists are ready. */
	public static void prepare(ChunkSectionsToRender.DrawIndirect sections) {
		GpuBufferSlice first = null;
		int count = 0, solid = 0;
		for (ChunkSectionLayer layer : ChunkSectionLayer.values()) {
			for (ChunkSectionsToRender.GpuMultiDrawIndexedIndirect draws : sections.drawGroupsPerLayer.getOrDefault(layer, List.of())) {
				GpuBufferSlice slice = draws.indirectCommandBuffer();
				if (first == null) {
					first = slice;
				} else if (slice.buffer() != first.buffer() || slice.offset() != first.offset() + (long) count * DRAW) {
					// Somebody else has made it.
					return;
				}
				count += draws.drawCount();
			}
			if (!layer.translucent()) {
				solid = count;
			}
		}
		if (first != null && count > 0) {
			TerrainCulling.prepare(first, count, solid, sections.chunkSectionInfos, DrawLists.INFO, ROOMS);
			prepared = sections;
		}
	}

	/** Some of the layers are drawn next. */
	public static void beginLayers(ChunkSectionsToRender sections, ChunkSectionLayer[] layers) {
		GpuBufferSlice projection = RenderSystem.getProjectionMatrixBuffer();
		GpuBuffer globals = RenderSystem.getGlobalSettingsUniform();
		if (sections == prepared && projection != null && globals != null && layers.length > 0) {
			TerrainCulling.begin(!layers[0].translucent(), projection, sections.terrainTransformUBO, globals.slice());
		}
	}

	public static void endLayers(ChunkSectionsToRender sections) {
		if (sections == prepared) {
			TerrainCulling.end();
		}
	}
}
