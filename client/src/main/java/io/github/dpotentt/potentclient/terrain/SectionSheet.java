package io.github.dpotentt.potentclient.terrain;

import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.pipeline.IndexType;
import java.util.Map;
//? if >=26.4
import net.minecraft.client.renderer.BindGroupLayouts;
//? end
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import org.jspecify.annotations.Nullable;

/**
 * Everything that has to be known about a finished section of the world to draw it, at one place. After it's made, the game's lock for
 * the buffers on the graphics card protects it.
 */
public final class SectionSheet {
	public static final int LAYERS = ChunkSectionLayer.values().length;
	/**
	 * Where {@link #numbers} has something, counted from the beginning of a layer: how many faces it has, where they and their shapes
	 * are in the buffer, where their order begins, and then the numbers of {@link FaceGroups}. Where faces have all of their corners,
	 * these are counted instead.
	 */
	static final int FACES = 0, FIRST_FACE = 1, FIRST_SHAPE = 2, FIRST_INDEX = 3, ENDS = 4, LIMITS = ENDS + FaceGroups.COUNT;
	/** How many numbers a layer has. */
	static final int SIZE = LIMITS + FaceGroups.OTHERS;
	/** What the shader counts in a buffer with faces. */
	//? if >=26.4
	private static final int STEP = BindGroupLayouts.TERRAIN_VERTEX_TEXEL_FORMAT.blockSize();
	//? else
	//- private static final int STEP = Layer.CORNER * Integer.BYTES;
	//? end

	final int[] numbers = new int[LAYERS * SIZE];
	/** For each layer, the buffer with its faces, and null as long as they aren't on the graphics card. */
	final @Nullable GpuBuffer[] faces = new GpuBuffer[LAYERS];
	/** The same for the order in which they are drawn, for layers that have one of their own, and the type of its numbers. */
	final @Nullable GpuBuffer[] orders = new GpuBuffer[LAYERS];
	final @Nullable IndexType[] types = new IndexType[LAYERS];
	private final @Nullable FaceGroups[] groups = new FaceGroups[LAYERS];
	/** How much {@link Room} the layers take that are drawn together. */
	private final int solidRoom, translucentRoom;

	/** Has to be made before the layers are sent to the graphics card, because it may change the order of their faces. */
	public SectionSheet(Map<ChunkSectionLayer, MeshData> layers) {
		layers.forEach((layer, mesh) -> {
			int number = layer.ordinal(), base = number * SIZE;
			this.numbers[base + FACES] = mesh.drawState().indexCount() / Layer.INDICES;
			this.types[number] = mesh.indexBuffer() == null ? null : mesh.drawState().indexType();
			// The translucent ones are sorted by their distance.
			FaceGroups groups = layer.translucent() ? null : FaceGroups.sort(mesh);
			this.groups[number] = groups;
			(groups == null ? FaceGroups.none(this.numbers[base + FACES]) : groups).write(this.numbers, base + ENDS, base + LIMITS);
		});
		this.solidRoom = measure(layers, false);
		this.translucentRoom = measure(layers, true);
	}

	private static int measure(Map<ChunkSectionLayer, MeshData> layers, boolean translucent) {
		if (!HiddenSections.areLeftOut() && !View.IS_USED) {
			return Room.UNKNOWN;
		}
		int room = Room.NOTHING;
		for (Map.Entry<ChunkSectionLayer, MeshData> layer : layers.entrySet()) {
			if (layer.getKey().translucent() == translucent) {
				room = Room.unite(room, Room.of(layer.getValue()));
			}
		}
		return room;
	}

	boolean isTranslucent() {
		//? if >=26.1
		return this.faces[ChunkSectionLayer.TRANSLUCENT.ordinal()] != null;
		//? else
		//- return this.faces[ChunkSectionLayer.TRANSLUCENT.ordinal()] != null || this.faces[ChunkSectionLayer.TRIPWIRE.ordinal()] != null;
		//? end
	}

	/** Where the faces of a layer are that look into the same direction, or null if they are in no such order. */
	public @Nullable FaceGroups groups(ChunkSectionLayer layer) {
		return this.groups[layer.ordinal()];
	}

	public int room(boolean translucent) {
		return translucent ? this.translucentRoom : this.solidRoom;
	}

	/**
	 * The faces of a layer or their order are in a buffer now, or, with null, they aren't any more.
	 *
	 * @param list   the number of the layer, or for its order, {@link #LAYERS} more
	 * @param offset in bytes
	 */
	public void place(int list, @Nullable GpuBuffer buffer, long offset) {
		int layer = list % LAYERS, base = layer * SIZE;
		if (list < LAYERS) {
			this.faces[layer] = buffer;
			this.numbers[base + FIRST_FACE] = (int) (offset / STEP);
			this.numbers[base + FIRST_SHAPE] = (int) ((offset + (long) this.numbers[base + FACES] * Layer.FACE_BYTES) / STEP);
		} else {
			IndexType type = this.types[layer];
			this.orders[layer] = buffer;
			this.numbers[base + FIRST_INDEX] = type == null ? 0 : (int) (offset / type.bytes);
		}
	}
}
