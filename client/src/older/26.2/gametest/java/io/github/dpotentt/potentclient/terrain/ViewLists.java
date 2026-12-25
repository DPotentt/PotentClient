package io.github.dpotentt.potentclient.terrain;

import com.mojang.blaze3d.IndexType;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.systems.RenderPass;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.DynamicUniforms;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.minecraft.client.renderer.texture.TextureAtlas;
import org.joml.Matrix4f;
import org.jspecify.annotations.Nullable;

/** What would be drawn of the world, as our lists have it and as the game's have it. */
public final class ViewLists {
	/** What the game has said about the sections in its lists, see DynamicUniformsMixin. */
	public static DynamicUniforms.ChunkSectionInfo[] told = {};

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
							0, 0, 0, draws.getInt(at + 2), draws.getInt(at),
							List.of(draws.getInt(at + 1), draws.getInt(at + 3))));
				}
				if (!parts.isEmpty()) {
					batches.add(new Batch(batch.faces, batch.order, batch.type, parts));
				}
			}
			layers.put(layer, batches);
		}
		Lists ours = new Lists(DrawLists.mostIndices, layers);
		check(ours);
		return ours;
	}

	/** The game gets the same in its own form. */
	private static void check(Lists ours) {
		List<DynamicUniforms.ChunkSectionInfo> infos = new ArrayList<>();
		IntArrayList numbers = DrawLists.INFOS;
		for (int info = 0; info < numbers.size(); info += DrawLists.INFO) {
			infos.add(new DynamicUniforms.ChunkSectionInfo(new Matrix4f(), numbers.getInt(info), numbers.getInt(info + 1), numbers.getInt(info + 2),
					Float.intBitsToFloat(numbers.getInt(info + 3)), 0, 0));
		}
		@SuppressWarnings("deprecation")
		var blocks = Minecraft.getInstance().getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS).getTextureView();
		Lists sent = read(SentLists.send(new Matrix4f(), blocks), infos, true);
		RandomViews.compare(ours, sent, "as the game gets it");
	}

	static Lists theirs(LevelRenderer renderer, boolean keepsOrder) {
		boolean isEnabled = DrawLists.isEnabled;
		DrawLists.isEnabled = false;
		try {
			ChunkSectionsToRender all = renderer.prepareChunkRenders(new Matrix4f());
			return read(all, List.of(told), false);
		} finally {
			DrawLists.isEnabled = isEnabled;
		}
	}

	/** @param isOurs whether the groups have the numbers of our batches. Those of the game are in the order of the first section that needs them */
	private static Lists read(ChunkSectionsToRender all, List<DynamicUniforms.ChunkSectionInfo> infos, boolean isOurs) {
		// The first section in the lists is always drawn, and ours are somewhere in the middle of all places.
		List<GpuBufferSlice> places = List.of(all.chunkSectionInfos());
		int[] first = {Integer.MAX_VALUE};
		all.drawGroupsPerLayer().values().forEach(groups -> groups.values().forEach(draws -> draws.forEach(draw -> {
			if (draw.uniformUploaderConsumer() != null) {
				first[0] = Math.min(first[0], number(draw, all.chunkSectionInfos(), places));
			}
		})));
		Map<ChunkSectionLayer, List<Batch>> layers = new EnumMap<>(ChunkSectionLayer.class);
		all.drawGroupsPerLayer().forEach((layer, groups) -> {
			record Numbered(int first, Batch batch) {
			}

			List<Numbered> batches = new ArrayList<>();
			groups.forEach((key, draws) -> {
				// Where something can be looked through, one list is for all buffers. For the comparison, it's cut where the buffers change.
				RenderPass.Draw<GpuBufferSlice[]> before = null;
				List<Part> parts = List.of();
				int number = 0;
				for (RenderPass.Draw<GpuBufferSlice[]> draw : layer.translucent() ? draws.reversed() : draws) {
					if (draw.uniformUploaderConsumer() != null) {
						number = number(draw, all.chunkSectionInfos(), places) - first[0];
					}
					if (before == null || before.vertexBuffer() != draw.vertexBuffer() || before.indexBuffer() != draw.indexBuffer()
							|| before.indexType() != draw.indexType()) {
						parts = new ArrayList<>();
						batches.add(new Numbered(layer.translucent() ? batches.size() : isOurs ? key : number, new Batch(draw.vertexBuffer(), draw.indexBuffer(),
								draw.indexType(), parts)));
					}
					before = draw;
					DynamicUniforms.ChunkSectionInfo info = infos.get(number);
					if (draw.indexCount() > 0) {
						parts.add(new Part(info.x(), info.y(), info.z(), info.visibility(), 0, 0, 0, draw.firstIndex(), draw.indexCount(),
								List.of(1, draw.baseVertex())));
					}
				}
			});
			layers.put(layer, batches.stream().sorted(Comparator.comparingInt(Numbered::first)).map(Numbered::batch).filter(batch -> !batch.parts.isEmpty())
					.toList());
		});
		return new Lists(all.maxIndicesRequired(), layers);
	}

	private static int number(RenderPass.Draw<GpuBufferSlice[]> draw, GpuBufferSlice[] infos, List<GpuBufferSlice> places) {
		GpuBufferSlice[] place = {null};
		draw.uniformUploaderConsumer().accept(infos, (name, slice) -> place[0] = slice);
		return (int) ((place[0].offset() - places.getFirst().offset()) / (places.size() < 2 ? 1 : places.get(1).offset() - places.getFirst().offset()));
	}
}
