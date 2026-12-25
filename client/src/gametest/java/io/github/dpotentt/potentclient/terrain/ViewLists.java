package io.github.dpotentt.potentclient.terrain;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.pipeline.IndexType;
import io.github.dpotentt.potentclient.gametest.Hidden;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.renderer.DynamicGpuData;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import org.jspecify.annotations.Nullable;

/** What would be drawn of the world, as our lists have it and as the game's have it. */
final class ViewLists {
	private ViewLists() {
	}

	/** Some faces of a section. It doesn't matter where in the lists they are, but they have to be in the same order. */
	record Part(int x, int y, int z, float visibility, int firstFace, int firstShape, int room, int firstIndex, int indices, List<Integer> rest) {
	}

	record Batch(GpuBuffer faces, @Nullable GpuBuffer order, @Nullable IndexType type, List<Part> parts) {
	}

	record Lists(int mostIndices, Map<ChunkSectionLayer, List<Batch>> layers) {
	}

	static Lists ours() {
		Map<ChunkSectionLayer, List<Batch>> layers = new EnumMap<>(ChunkSectionLayer.class);
		for (ChunkSectionLayer layer : ChunkSectionLayer.values()) {
			List<Batch> batches = new ArrayList<>();
			for (DrawLists.Batch batch : DrawLists.BATCHES.get(layer.ordinal())) {
				List<Part> parts = new ArrayList<>();
				for (int at = 0; at < batch.draws.size(); at += DrawLists.DRAW) {
					IntArrayList draws = batch.draws, infos = DrawLists.INFOS;
					int number = draws.getInt(at + 4), info = number * DrawLists.INFO;
					parts.add(new Part(infos.getInt(info), infos.getInt(info + 1), infos.getInt(info + 2), Float.intBitsToFloat(infos.getInt(info + 3)),
							//? if >=26.4
							infos.getInt(info + 4), infos.getInt(info + 5),
							//? else
							//- 0, 0,
							//? end
							room(number), draws.getInt(at + 2), draws.getInt(at),
							List.of(draws.getInt(at + 1), draws.getInt(at + 3))));
				}
				if (!parts.isEmpty()) {
					batches.add(new Batch(batch.faces, batch.order, batch.type, parts));
				}
			}
			layers.put(layer, batches);
		}
		return new Lists(DrawLists.mostIndices, layers);
	}

	static Lists theirs(LevelRenderer renderer, boolean keepsOrder) {
		HiddenSections.begin();
		List<DynamicGpuData.ChunkSectionInfo> infos = new ArrayList<>();
		Map<ChunkSectionLayer, List<Object>> groups = new EnumMap<>(ChunkSectionLayer.class);
		for (ChunkSectionLayer layer : ChunkSectionLayer.values()) {
			groups.put(layer, new ArrayList<>());
		}
		int mostIndices;
		try {
			Method extract = LevelRenderer.class.getDeclaredMethod("extractSectionDrawGroups", boolean.class, List.class, Map.class);
			extract.setAccessible(true);
			mostIndices = (int) extract.invoke(renderer, keepsOrder, infos, groups);
		} catch (ReflectiveOperationException e) {
			throw new AssertionError(e);
		}
		Map<ChunkSectionLayer, List<Batch>> layers = new EnumMap<>(ChunkSectionLayer.class);
		groups.forEach((layer, all) -> {
			boolean isReversed = keepsOrder && layer.translucent();
			List<Batch> batches = new ArrayList<>();
			for (Object group : isReversed ? all.reversed() : all) {
				@SuppressWarnings("unchecked")
				List<DynamicGpuData.IndexedDraw> draws = (List<DynamicGpuData.IndexedDraw>) Hidden.get(group.getClass(), group, "draws");
				List<Part> parts = new ArrayList<>();
				for (DynamicGpuData.IndexedDraw draw : isReversed ? draws.reversed() : draws) {
					DynamicGpuData.ChunkSectionInfo info = infos.get(draw.baseInstance());
					// The game can't deal with an empty list, so there may be something that draws nothing.
					if (draw.indexCount() > 0) {
						parts.add(new Part(info.x(), info.y(), info.z(), info.visibility(),
								//? if >=26.4
								info.bufferStartOffset(), info.bakedBufferOffset(),
								//? else
								//- 0, 0,
								//? end
								room(draw.baseInstance()), draw.firstIndex(), draw.indexCount(), List.of(draw.instanceCount(), draw.baseVertex())));
					}
				}
				if (!parts.isEmpty()) {
					GpuBufferSlice order = (GpuBufferSlice) Hidden.get(group.getClass(), group, "indexBuffer");
					batches.add(new Batch(((GpuBufferSlice) Hidden.get(group.getClass(), group, "vertexBuffer")).buffer(),
							order == null ? null : order.buffer(), (IndexType) Hidden.get(group.getClass(), group, "indexType"), parts));
				}
			}
			layers.put(layer, batches);
		});
		return new Lists(mostIndices, layers);
	}

	private static int room(int number) {
		//? if >=26.4
		return HiddenSections.areLeftOut() ? HiddenSections.ROOMS.getInt(number) : 0;
		//? else
		//- // The game has only one number for all layers of a section here.
		//- return 0;
		//? end
	}
}
