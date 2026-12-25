package io.github.dpotentt.potentclient.terrain;

import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.util.BitStorage;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.GlobalPalette;
import net.minecraft.world.level.chunk.Palette;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.lighting.LightEngine;
import net.minecraft.world.level.lighting.SkyLightSectionStorage;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;

/**
 * Memory outside of Java's, through which a thread tells Rust about a section, and learns what came out. The numbers here
 * are where things are in {@code Input} ({@code renderer/terrain/src/area.rs}) and {@code Made} ({@code renderer/ffi/src/terrain.rs}).
 */
@SuppressWarnings("restricted")
final class Workspace {
	private static final int SECTIONS = 27;
	private static final int SOFT_SHADOWS = 1, FABRIC_LIGHT = 2;
	/** Which game Rust has to be like, {@code Edition} in the same file. */
	//? if >=26.2
	private static final int EDITION = 0;
	//? elif >=26.1
	//- private static final int EDITION = 1 << 4;
	//? else
	//- private static final int EDITION = 2 << 4;
	//? end
	private static final int OPTIONS = 12, SHADING = 16, BLOCKS = 40, BLOCKS_SIZE = 20, LIGHT = BLOCKS + SECTIONS * BLOCKS_SIZE, LIGHT_SIZE = 12;
	/** How long the description is, before the data that it refers to. */
	static final int HEADER = LIGHT + SECTIONS * 2 * LIGHT_SIZE + 4;
	/** For each section 4096 different blocks with 16 bits each, and twice half a byte for the light. More than that can't come. */
	private static final int CAPACITY = HEADER + SECTIONS * (4096 * 4 + 4096 * 2 + 2 * DataLayer.SIZE);

	/** Everywhere the same up to 15, and then: half a byte for each place, or only for the lowest ones. */
	private static final int EACH = 16, LOWEST = 17;
	/** Half a byte for each of the 16×16 places at one height. */
	private static final int LIGHT_ROW = DataLayer.LAYER_SIZE;

	private static final int MADE = 128;
	private static final int QUESTIONS = 4, TINTS = 8, ENTITIES = 12, QUESTION_LIST = 16, TINT_LIST = 24, ENTITY_LIST = 32, VISIBILITY = 40, LAYERS = 48;
	static final int DONE = 0, ASKS = 1;
	private static final int TARGETS = 4 * Long.BYTES;

	private static final Direction[] DIRECTIONS = Direction.values();

	private final MesherLibrary library;
	private final long mesher;
	private final MemorySegment input;
	private final long header;
	private final long made;
	private final long targets;
	private long colours;
	/** How many colours there is room for. */
	private int colourCount = 1024;
	/** How many bytes of the input are in use. */
	private int used;

	Workspace(MesherLibrary library) {
		this.library = library;
		this.mesher = library.openMesher();
		// Most of it is never touched, so the operating system never has to find memory for it.
		this.header = MemoryUtil.nmemAllocChecked(CAPACITY);
		this.input = MemorySegment.ofAddress(this.header).reinterpret(CAPACITY);
		this.made = MemoryUtil.nmemAllocChecked(MADE + TARGETS);
		this.targets = this.made + MADE;
		this.colours = MemoryUtil.nmemAllocChecked(4L * this.colourCount);
	}

	/** Puts everything there that decides on how a section looks. Blocks that haven't been seen before are explained on the way. */
	void describe(SectionPos section, RenderSectionRegion region, boolean softShadows, Lessons lessons) {
		MemoryUtil.memPutInt(this.header, section.minBlockX());
		MemoryUtil.memPutInt(this.header + 4, section.minBlockY());
		MemoryUtil.memPutInt(this.header + 8, section.minBlockZ());
		MemoryUtil.memPutInt(this.header + OPTIONS, (softShadows ? SOFT_SHADOWS : 0) | (OtherMods.FABRIC_LIGHT ? FABRIC_LIGHT : 0) | EDITION);
		for (Direction direction : DIRECTIONS) {
			MemoryUtil.memPutFloat(this.header + SHADING + 4L * direction.ordinal(), region.cardinalLighting().byFace(direction));
		}
		this.used = HEADER;
		LevelLightEngine engine = region.getLightEngine();
		for (int number = 0; number < SECTIONS; number++) {
			int above = number / 3 % 3 - 1;
			this.describeBlocks(this.header + BLOCKS + (long) number * BLOCKS_SIZE, region.sections[number].section, above, lessons);
			long node = SectionPos.asLong(section.x() + number % 3 - 1, section.y() + above, section.z() + number / 9 - 1);
			long light = this.header + LIGHT + 2L * number * LIGHT_SIZE;
			this.describeBlockLight(light, engine.blockEngine, node, above);
			this.describeSkyLight(light + LIGHT_SIZE, engine.skyEngine, node, above);
		}
	}

	private void describeBlocks(long target, @Nullable PalettedContainer<BlockState> blocks, int above, Lessons lessons) {
		if (blocks == null) {
			MemoryUtil.memSet(target, 0, BLOCKS_SIZE);
			return;
		}
		PalettedContainer.Data<BlockState> data = blocks.data;
		Palette<BlockState> palette = data.palette();
		BitStorage storage = data.storage();
		int bits = storage.getBits();
		int first = (this.used - HEADER) / Integer.BYTES;
		int count;
		long[] places = storage.getRaw();
		if (palette instanceof GlobalPalette) {
			// There are so many different blocks that the game doesn't make a list. We do.
			Int2IntOpenHashMap numbers = new Int2IntOpenHashMap();
			bits = 16;
			places = new long[4096 / 4];
			for (int place = 0; place < 4096; place++) {
				int state = storage.get(place);
				int number = numbers.getOrDefault(state, -1);
				if (number < 0) {
					number = numbers.size();
					numbers.put(state, number);
					this.put(lessons.number(Block.stateById(state)));
				}
				places[place / 4] |= (long) number << 16 * (place % 4);
			}
			count = numbers.size();
		} else {
			count = palette.getSize();
			for (int number = 0; number < count; number++) {
				this.put(lessons.number(palette.valueFor(number)));
			}
		}
		if ((count & 1) != 0) {
			this.put(0);
		}
		// Of the sections above and below, only the next two rows matter.
		int skipped = 0, end = places.length;
		if (bits > 0 && above != 0) {
			int inEach = Long.SIZE / bits;
			skipped = above < 0 ? (14 << 8) / inEach : 0;
			end = above < 0 ? end : (2 << 8) / inEach + 1;
		}
		MemoryUtil.memPutInt(target, first);
		MemoryUtil.memPutInt(target + 4, count);
		MemoryUtil.memPutInt(target + 8, bits);
		MemoryUtil.memPutInt(target + 12, (this.used - HEADER) / Long.BYTES);
		MemoryUtil.memPutInt(target + 16, skipped);
		MemorySegment.copy(places, skipped, this.input, ValueLayout.JAVA_LONG, this.used, end - skipped);
		this.used += (end - skipped) * Long.BYTES;
	}

	private void put(int value) {
		MemoryUtil.memPutInt(this.header + this.used, value);
		this.used += Integer.BYTES;
	}

	private void describeBlockLight(long target, @Nullable LightEngine<?, ?> engine, long section, int above) {
		DataLayer layer = engine == null ? null : engine.storage.visibleSectionData.getLayer(section);
		this.describeLight(target, layer, 0, above, false);
	}

	/** The same rules as in {@link SkyLightSectionStorage}: sections without light of their own get it from above. */
	private void describeSkyLight(long target, @Nullable LightEngine<?, ?> engine, long section, int above) {
		if (engine == null) {
			MemoryUtil.memPutInt(target, 0);
			return;
		}
		SkyLightSectionStorage.SkyDataLayerStorageMap sections = (SkyLightSectionStorage.SkyDataLayerStorageMap) engine.storage.visibleSectionData;
		int top = sections.topSections.get(SectionPos.getZeroNode(section));
		int y = SectionPos.y(section);
		DataLayer layer = null;
		boolean fromAbove = false;
		if (top != sections.currentLowestY) {
			for (; y < top; y++) {
				layer = sections.getLayer(section);
				if (layer != null) {
					break;
				}
				section = SectionPos.offset(section, Direction.UP);
				fromAbove = true;
			}
		}
		this.describeLight(target, layer, 15, above, fromAbove);
	}

	private void describeLight(long target, @Nullable DataLayer layer, int otherwise, int above, boolean fromAbove) {
		byte[] light = layer == null ? null : layer.data;
		if (light == null) {
			MemoryUtil.memPutInt(target, layer == null ? otherwise : layer.defaultValue);
			return;
		}
		// Of the sections above and below, only the next row matters.
		int skipped = above < 0 && !fromAbove ? 15 * LIGHT_ROW : 0;
		int length = above != 0 || fromAbove ? LIGHT_ROW : DataLayer.SIZE;
		MemoryUtil.memPutInt(target, fromAbove ? LOWEST : EACH);
		MemoryUtil.memPutInt(target + 4, this.used - HEADER);
		MemoryUtil.memPutInt(target + 8, skipped);
		MemorySegment.copy(light, skipped, this.input, ValueLayout.JAVA_BYTE, this.used, length);
		this.used += length;
	}

	/** Makes the section that was described last. Returns {@link #DONE}, {@link #ASKS}, or something else if only the game can make it. */
	int make(Lessons lessons) {
		this.library.make(this.mesher, lessons.terrain(), this.header, (this.used - HEADER) / Long.BYTES, this.made);
		return MemoryUtil.memGetInt(this.made);
	}

	/** Answers all questions, so that the section can be made again. */
	void answer(Lessons lessons) {
		long question = MemoryUtil.memGetLong(this.made + QUESTION_LIST);
		for (int left = MemoryUtil.memGetInt(this.made + QUESTIONS); left > 0; left--, question += 16) {
			lessons.answer(MemoryUtil.memGetInt(question), MemoryUtil.memGetInt(question + 4), MemoryUtil.memGetInt(question + 8),
					MemoryUtil.memGetInt(question + 12));
		}
		lessons.tell();
	}

	/** A place in the section, as {@code x | y << 4 | z << 8}, and what is asked for or is there. */
	@FunctionalInterface
	interface Asker {
		int colour(int place, int state, int index);
	}

	/** Collects the colours that depend on the place. */
	void colour(Asker asker) {
		int count = MemoryUtil.memGetInt(this.made + TINTS);
		if (count > this.colourCount) {
			this.colourCount = Math.max(count, 2 * this.colourCount);
			this.colours = MemoryUtil.nmemReallocChecked(this.colours, 4L * this.colourCount);
		}
		long tint = MemoryUtil.memGetLong(this.made + TINT_LIST);
		for (int number = 0; number < count; number++, tint += 12) {
			MemoryUtil.memPutInt(this.colours + 4L * number, asker.colour(MemoryUtil.memGetInt(tint), MemoryUtil.memGetInt(tint + 4),
					MemoryUtil.memGetInt(tint + 8)));
		}
	}

	int entities() {
		return MemoryUtil.memGetInt(this.made + ENTITIES);
	}

	/** Where one of the blocks is that have something to be drawn in another way. */
	int entity(int number) {
		return MemoryUtil.memGetInt(MemoryUtil.memGetLong(this.made + ENTITY_LIST) + 4L * number);
	}

	/** One bit for each pair of directions, if one can look through the section from one to the other. */
	long visibility() {
		return MemoryUtil.memGetLong(this.made + VISIBILITY);
	}

	/** The number of faces in a layer. */
	int faces(int layer) {
		return MemoryUtil.memGetInt(this.made + LAYERS + 8L * layer);
	}

	/** The number of different ones. */
	int shapes(int layer) {
		return MemoryUtil.memGetInt(this.made + LAYERS + 8L * layer + 4);
	}

	/** Says where the faces of a layer should go. */
	void target(int layer, long address) {
		MemoryUtil.memPutLong(this.targets + 8L * layer, address);
	}

	/** Writes all layers to their targets. */
	void write(Lessons lessons) {
		this.library.write(this.mesher, lessons.terrain(), this.colours, this.targets);
	}
}
