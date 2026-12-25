//? file >=26.1
package io.github.dpotentt.potentclient.terrain;

import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTextureView;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.function.BiConsumer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import org.joml.Matrix4fc;
import org.lwjgl.system.MemoryUtil;

/**
 * Hands the {@link DrawLists} over to the game. In these versions, it gives the graphics card one draw after the other, and tells it for
 * each section where that is.
 */
public final class SentLists {
	/** What the shader wants to know about a section (chunksection.glsl): the view, how far it's faded in, how large the picture with all blocks is, and where it is. */
	private static final int VISIBILITY = 64, WIDTH = 72, HEIGHT = 76, PLACE = 80;
	private static final GpuBufferSlice[] NONE = {};
	/** For each section in the list, what tells the graphics card about it. These are the same in all frames. */
	private static final List<BiConsumer<GpuBufferSlice[], RenderPass.UniformUploader>> TELL = new ArrayList<>();

	private SentLists() {
	}

	/** @param blocks the picture with all blocks */
	public static ChunkSectionsToRender send(Matrix4fc view, GpuTextureView blocks) {
		IntArrayList infos = DrawLists.INFOS;
		int sections = infos.size() / DrawLists.INFO, first = 0;
		GpuBufferSlice[] places = NONE;
		if (sections > 0) {
			int width = blocks.getWidth(0), height = blocks.getHeight(0);
			BulkStorage storage = (BulkStorage) RenderSystem.getDynamicUniforms().chunkSections;
			BulkStorage.Written written = storage.potent$write(sections, (address, bytes) -> {
				int[] numbers = infos.elements();
				for (int section = 0; section < sections; section++) {
					int info = section * DrawLists.INFO;
					long place = address + (long) section * bytes;
					view.getToAddress(place);
					MemoryUtil.memPutInt(place + VISIBILITY, numbers[info + 3]);
					MemoryUtil.memPutInt(place + WIDTH, width);
					MemoryUtil.memPutInt(place + HEIGHT, height);
					MemoryUtil.memPutInt(place + PLACE, numbers[info]);
					MemoryUtil.memPutInt(place + PLACE + 4, numbers[info + 1]);
					MemoryUtil.memPutInt(place + PLACE + 8, numbers[info + 2]);
				}
			});
			places = written.entries();
			first = written.first();
		}
		EnumMap<ChunkSectionLayer, Int2ObjectOpenHashMap<List<RenderPass.Draw<GpuBufferSlice[]>>>> layers = new EnumMap<>(ChunkSectionLayer.class);
		for (ChunkSectionLayer layer : ChunkSectionLayer.values()) {
			Int2ObjectOpenHashMap<List<RenderPass.Draw<GpuBufferSlice[]>>> groups = new Int2ObjectOpenHashMap<>();
			layers.put(layer, groups);
			List<DrawLists.Batch> batches = DrawLists.BATCHES.get(layer.ordinal());
			if (layer.translucent()) {
				// They have to stay in this order, whatever buffers they need, and the game begins with the last one.
				List<RenderPass.Draw<GpuBufferSlice[]>> draws = new ArrayList<>();
				for (int batch = batches.size() - 1; batch >= 0; batch--) {
					add(batches.get(batch), draws, first, true);
				}
				groups.put(0, draws);
			} else {
				for (int batch = 0; batch < batches.size(); batch++) {
					List<RenderPass.Draw<GpuBufferSlice[]>> draws = new ArrayList<>(batches.get(batch).count());
					add(batches.get(batch), draws, first, false);
					groups.put(batch, draws);
				}
			}
		}
		return new ChunkSectionsToRender(blocks, layers, DrawLists.mostIndices, places);
	}

	private static void add(DrawLists.Batch batch, List<RenderPass.Draw<GpuBufferSlice[]>> draws, int first, boolean isReversed) {
		int[] numbers = batch.draws.elements();
		int size = batch.draws.size(), told = -1;
		for (int at = 0; at < size; at += DrawLists.DRAW) {
			int draw = isReversed ? size - DrawLists.DRAW - at : at;
			int section = first + numbers[draw + 4];
			// The next draws of the same section needn't say it again.
			boolean isKnown = !isReversed && section == told;
			told = section;
			draws.add(new RenderPass.Draw<>(0, batch.faces, batch.order, batch.type, numbers[draw + 2], numbers[draw], numbers[draw + 3],
					isKnown ? null : tell(section)));
		}
	}

	private static BiConsumer<GpuBufferSlice[], RenderPass.UniformUploader> tell(int section) {
		while (TELL.size() <= section) {
			int number = TELL.size();
			TELL.add((places, uploader) -> uploader.upload("ChunkSection", places[number]));
		}
		return TELL.get(section);
	}
}
