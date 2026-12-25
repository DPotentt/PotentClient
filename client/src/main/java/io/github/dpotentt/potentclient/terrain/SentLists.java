package io.github.dpotentt.potentclient.terrain;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import net.minecraft.client.renderer.DynamicGpuData;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;

/** Sends the {@link DrawLists} to the graphics card. */
public final class SentLists {
	private SentLists() {
	}

	/** @param view what the shader wants to know about the camera */
	public static ChunkSectionsToRender send(GpuBufferSlice view) {
		int count = 0;
		for (List<DrawLists.Batch> batches : DrawLists.BATCHES) {
			for (DrawLists.Batch batch : batches) {
				count += batch.count();
			}
		}
		EnumMap<ChunkSectionLayer, List<ChunkSectionsToRender.GpuMultiDrawIndexedIndirect>> layers = new EnumMap<>(ChunkSectionLayer.class);
		for (ChunkSectionLayer layer : ChunkSectionLayer.values()) {
			layers.put(layer, new ArrayList<>());
		}
		GpuBufferSlice infos = new GpuBufferSlice(null, 0, 0);
		if (count > 0) {
			DynamicGpuData storages = RenderSystem.getDynamicUniforms();
			// This writes nothing, but it makes the storages if they don't exist yet.
			storages.writeChunkSectionsInstanced(List.of());
			storages.writeChunkSectionCommands(List.of());
			infos = ((BulkStorage) storages.chunkSections).potent$write(DrawLists.INFOS.size() / DrawLists.INFO,
					target -> target.put(DrawLists.INFOS.elements(), 0, DrawLists.INFOS.size()));
			GpuBufferSlice draws = ((BulkStorage) storages.chunkSectionsCommandBuffer).potent$write(count,
					target -> DrawLists.BATCHES.forEach(batches -> batches.forEach(batch -> target.put(batch.draws.elements(), 0, batch.draws.size()))));
			long offset = 0;
			for (ChunkSectionLayer layer : ChunkSectionLayer.values()) {
				for (DrawLists.Batch batch : DrawLists.BATCHES.get(layer.ordinal())) {
					int bytes = batch.draws.size() * Integer.BYTES;
					if (bytes > 0) {
						layers.get(layer).add(new ChunkSectionsToRender.GpuMultiDrawIndexedIndirect(batch.faces.slice(),
								batch.order == null ? null : batch.order.slice(), batch.type, draws.slice(offset, bytes), batch.count()));
						offset += bytes;
					}
				}
			}
		}
		if (DrawLists.mostIndices > 0) {
			RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS).requestIndexCount(DrawLists.mostIndices);
		}
		ChunkSectionsToRender.DrawIndirect lists = new ChunkSectionsToRender.DrawIndirect(view, layers, DrawLists.mostIndices, infos);
		if (HiddenSections.areLeftOut()) {
			HiddenSections.prepare(lists);
		}
		return lists;
	}
}
