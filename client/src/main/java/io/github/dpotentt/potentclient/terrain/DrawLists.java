package io.github.dpotentt.potentclient.terrain;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.pipeline.IndexType;
import io.github.dpotentt.potentclient.PotentClient;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.SectionMesh;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.core.SectionPos;
import net.minecraft.util.Util;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Tells the graphics card what it has to draw of the world. In every frame, the game makes several objects for each layer of each visible
 * section, and looks up in tables where they are. Here, the sections have their numbers ready ({@link SectionSheet}), and these are
 * only copied. Only used by the thread that draws.
 */
public final class DrawLists {
	/** How many numbers the game's shader has about a section, and how many a draw has. */
	static final int INFO = Layer.CORNER == 0 ? 6 : 4, DRAW = 5;
	private static final ChunkSectionLayer[] LAYERS = ChunkSectionLayer.values();

	/** The tests also want to see what the game does without it. */
	static boolean isEnabled = Terrain.LISTS && isUnchanged();
	/** For each layer of a section that is drawn, where it is in the world and in the buffers. */
	static final IntArrayList INFOS = new IntArrayList();
	/** Which of the visible sections have something that can be looked through. */
	private static final IntArrayList TRANSLUCENT = new IntArrayList();
	/** For each layer, what is drawn with the same buffers. */
	static final List<List<Batch>> BATCHES = Stream.of(LAYERS).<List<Batch>>map(layer -> new ArrayList<>()).toList();
	/** Lists that aren't used at the moment, so that they needn't grow again. */
	private static final ArrayDeque<IntArrayList> SPARE = new ArrayDeque<>();
	/** How far the camera is from the corner of a section, along each direction of {@link FaceGroups}. */
	private static final float[] ALONG = new float[FaceGroups.OTHERS];
	/** The most indices that a layer without an order of its own needs. */
	static int mostIndices;

	private DrawLists() {
	}

	/** Draws that need the same buffers. */
	static final class Batch {
		final GpuBuffer faces;
		final @Nullable GpuBuffer order;
		final @Nullable IndexType type;
		final IntArrayList draws = SPARE.isEmpty() ? new IntArrayList() : SPARE.pop();

		Batch(GpuBuffer faces, @Nullable GpuBuffer order, @Nullable IndexType type) {
			this.faces = faces;
			this.order = order;
			this.type = type;
		}

		int count() {
			return this.draws.size() / DRAW;
		}
	}

	private static boolean isUnchanged() {
		//? if >=26.3
		String stranger = OtherMods.stranger(LevelRenderer.class, "prepareChunkRendersIndirect", "extractSectionDrawGroups");
		//? else
		//- String stranger = OtherMods.stranger(LevelRenderer.class, "prepareChunkRenders");
		//? end
		if (stranger != null) {
			PotentClient.LOG.info("The game prepares the world for drawing by itself, because {} changes that", stranger);
		}
		return stranger == null;
	}

	/** Whether the game's own way isn't needed. */
	public static boolean areUsed() {
		return isEnabled;
	}

	/**
	 * Does the same as the game's {@code prepareChunkRendersIndirect}.
	 *
	 * @param fade       how many milliseconds it takes until a new section can be seen completely
	 * @param keepsOrder whether the farthest section has to be drawn first where something can be looked through
	 * @return whether {@link SentLists} can send it now. Otherwise, the game has to do it, now and from now on.
	 */
	public static boolean prepare(SectionRenderDispatcher dispatcher, List<SectionRenderDispatcher.RenderSection> visible, Vec3 camera, long fade,
			boolean keepsOrder) {
		collect(dispatcher, visible, camera, fade, keepsOrder);
		return isEnabled;
	}

	/** Fills the lists. */
	static void collect(SectionRenderDispatcher dispatcher, List<SectionRenderDispatcher.RenderSection> visible, Vec3 camera, long fade,
			boolean keepsOrder) {
		INFOS.clear();
		TRANSLUCENT.clear();
		mostIndices = 0;
		for (List<Batch> batches : BATCHES) {
			for (Batch batch : batches) {
				batch.draws.clear();
				SPARE.push(batch.draws);
			}
			batches.clear();
		}
		HiddenSections.begin();
		long now = Util.getMillis();
		//? if >=26.1
		dispatcher.lock();
		//? end
		try {
			for (int index = 0, count = visible.size(); index < count; index++) {
				SectionRenderDispatcher.RenderSection section = visible.get(index);
				SectionSheet sheet = sheetOf(section.getSectionMesh());
				if (sheet == null) {
					continue;
				}
				add(section, sheet, false, false, camera, now, fade);
				if (!sheet.isTranslucent()) {
					continue;
				}
				if (keepsOrder) {
					TRANSLUCENT.add(index);
				} else {
					add(section, sheet, true, false, camera, now, fade);
				}
			}
			for (int place = TRANSLUCENT.size() - 1; place >= 0; place--) {
				SectionRenderDispatcher.RenderSection section = visible.get(TRANSLUCENT.getInt(place));
				SectionSheet sheet = sheetOf(section.getSectionMesh());
				if (sheet != null) {
					add(section, sheet, true, true, camera, now, fade);
				}
			}
		} finally {
			//? if >=26.1
			dispatcher.unlock();
			//? end
		}
	}

	private static @Nullable SectionSheet sheetOf(SectionMesh mesh) {
		if (mesh instanceof SectionNotes notes) {
			return notes.potent$sheet();
		}
		if (mesh.hasRenderableLayers() && isEnabled) {
			isEnabled = false;
			PotentClient.LOG.warn("The game prepares the world for drawing by itself from now on, because another mod has its own sections: {}",
					mesh.getClass().getName());
		}
		return null;
	}

	private static void add(SectionRenderDispatcher.RenderSection section, SectionSheet sheet, boolean translucent, boolean keepsOrder, Vec3 camera,
			long now, long fade) {
		long node = section.getSectionNode();
		int x = SectionPos.sectionToBlockCoord(SectionPos.x(node));
		int y = SectionPos.sectionToBlockCoord(SectionPos.y(node));
		int z = SectionPos.sectionToBlockCoord(SectionPos.z(node));
		int room = sheet.room(translucent);
		if (!View.contains(room, (float) (x - camera.x), (float) (y - camera.y), (float) (z - camera.z))) {
			return;
		}
		FaceGroups.look(camera.x - x, camera.y - y, camera.z - z, ALONG);
		float visibility = section.getVisibility(now, fade);
		boolean isListed = false;
		for (int layer = 0; layer < LAYERS.length; layer++) {
			GpuBuffer faces = sheet.faces[layer];
			if (faces == null || LAYERS[layer].translucent() != translucent) {
				continue;
			}
			GpuBuffer order = sheet.orders[layer];
			IndexType type = sheet.types[layer];
			if (type != null && order == null) {
				// Its order isn't there yet.
				continue;
			}
			int[] numbers = sheet.numbers;
			int base = layer * SectionSheet.SIZE;
			Batch batch = batch(BATCHES.get(layer), faces, order, type, keepsOrder);
			if (order == null) {
				mostIndices = Math.max(mostIndices, numbers[base + SectionSheet.FACES] * Layer.INDICES);
			}
			int corner = Layer.CORNER == 0 ? 0 : numbers[base + SectionSheet.FIRST_FACE];
			int info = INFOS.size() / INFO - (isListed ? 1 : 0);
			if (FaceGroups.draw(numbers, base + SectionSheet.ENDS, base + SectionSheet.LIMITS, ALONG, numbers[base + SectionSheet.FIRST_INDEX],
					corner, info, batch.draws) && !isListed) {
				INFOS.add(x);
				INFOS.add(y);
				INFOS.add(z);
				INFOS.add(Float.floatToRawIntBits(visibility));
				if (Layer.CORNER == 0) {
					INFOS.add(numbers[base + SectionSheet.FIRST_FACE]);
					INFOS.add(numbers[base + SectionSheet.FIRST_SHAPE]);
				} else {
					// It's the same for all layers.
					isListed = true;
				}
				HiddenSections.add(room);
			}
		}
	}

	/** @param keepsOrder whether only the last one may be continued */
	private static Batch batch(List<Batch> batches, GpuBuffer faces, @Nullable GpuBuffer order, @Nullable IndexType type, boolean keepsOrder) {
		//? if >=26.1
		for (int index = batches.size() - 1; index >= 0; index--) {
			Batch batch = batches.get(index);
			if (batch.faces == faces && batch.order == order && batch.type == type) {
				return batch;
			}
			if (keepsOrder) {
				break;
			}
		}
		//? end
		// Before, every section has buffers of its own.
		Batch batch = new Batch(faces, order, type);
		batches.add(batch);
		return batch;
	}
}
