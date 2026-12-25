package io.github.dpotentt.potentclient.terrain;

import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexSorting;
import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import io.github.dpotentt.potentclient.PotentClient;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Supplier;
//? if <=26.1.2
//- import net.minecraft.client.Minecraft;
//? end
import net.minecraft.client.color.block.BlockColors;
//? if >=26.1
import net.minecraft.client.color.block.BlockTintSource;
//? else
//- import com.mojang.blaze3d.vertex.DefaultVertexFormat;
//- import net.minecraft.client.renderer.BiomeColors;
//- import net.minecraft.client.renderer.block.BlockRenderDispatcher;
//? end
import net.minecraft.client.renderer.SectionBufferBuilderPack;
//? if >=26.1
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.block.FluidStateModelSet;
//? end
//? if <=26.1.2
//- import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
//? end
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

/**
 * Makes sections of the world in Rust instead of Java, with exactly the same result. One of the game's section compilers has one
 * of these, and several threads use it at once.
 */
public final class Mesher {
	private static final ChunkSectionLayer[] LAYERS = ChunkSectionLayer.values();
	/** A fluid's own colour, among those that Rust asks for. */
	private static final int FLUID = -1;

	/** So often, Rust may ask something about a section. Usually it does it once or twice. */
	private static final int MOST_QUESTIONS = 100;
	/** Another mod is in the way, or something went wrong. From then on, the game makes everything by itself. */
	static volatile boolean gaveUp = !isPossible();
	/** Goes up when the server has changed what counts for blocks. */
	private static volatile int tagTurn;
	/** Room for one section, for each thread that is making one. */
	private static final ConcurrentLinkedQueue<Workspace> SPACES = new ConcurrentLinkedQueue<>();

	//? if >=26.1
	private final boolean softShadows;
	private final boolean cutoutLeaves;
	private final BlockStateModelSet models;
	private final FluidStateModelSet fluidModels;
	//? else
	//- private final BlockRenderDispatcher blocks;
	//? end
	private final BlockColors colours;
	private volatile @Nullable Lessons lessons;
	private volatile int lessonsTurn;

	//? if >=26.1
	public Mesher(boolean softShadows, boolean cutoutLeaves, BlockStateModelSet models, FluidStateModelSet fluidModels, BlockColors colours) {
		this.softShadows = softShadows;
		this.cutoutLeaves = cutoutLeaves;
		this.models = models;
		this.fluidModels = fluidModels;
	//? else
	//- public Mesher(BlockRenderDispatcher blocks, BlockColors colours) {
	//- 	this.blocks = blocks;
	//? end
		this.colours = colours;
	}

	public static boolean isEnabled() {
		return Terrain.MESHER && !gaveUp;
	}

	private static boolean isPossible() {
		if (!Terrain.MESHER) {
			return true;
		}
		if (MesherLibrary.get() == null) {
			return false;
		}
		String reason;
		try {
			reason = OtherMods.inTheWay();
		} catch (RuntimeException | LinkageError e) {
			// Another mod has changed the game in a way that can't even be looked at.
			reason = e.toString();
		}
		if (reason != null) {
			PotentClient.LOG.warn("Minecraft builds the terrain by itself, because of {}", reason);
		}
		return reason == null;
	}

	/** The server has sent new tags, and some blocks go by them. */
	public static void forgetTags() {
		tagTurn++;
	}

	private boolean isOutdated(@Nullable Lessons lessons, int turn) {
		//? if >=26.1
		return lessons == null || this.lessonsTurn != turn;
		//? else
		//- return lessons == null || this.lessonsTurn != turn || lessons.isOutdated();
		//? end
	}

	private Lessons lessons(MesherLibrary library) {
		int turn = tagTurn;
		Lessons lessons = this.lessons;
		if (this.isOutdated(lessons, turn)) {
			synchronized (this) {
				lessons = this.lessons;
				if (this.isOutdated(lessons, turn)) {
					//? if >=26.1
					lessons = new Lessons(library, this.models, this.fluidModels, this.colours, this.cutoutLeaves);
					//? else
					//- lessons = new Lessons(library, this.blocks, this.colours);
					//? end
					this.lessonsTurn = turn;
					this.lessons = lessons;
				}
			}
		}
		return Objects.requireNonNull(lessons);
	}

	/**
	 * Makes a section, in one way or the other.
	 *
	 * @param mesher null if the game has to make all of them
	 * @param game   makes it as the game does
	 */
	public static SectionCompiler.Results compile(@Nullable Mesher mesher, SectionPos section, RenderSectionRegion region, VertexSorting sorting,
			SectionBufferBuilderPack builders, Supplier<SectionCompiler.Results> game) {
		if (Terrain.TIMES) {
			return Trial.compile(mesher, section, region, sorting, builders, game);
		}
		SectionCompiler.Results results = mesher == null ? null : mesher.compile(section, region, sorting, builders);
		return results == null ? game.get() : results;
	}

	/** Returns the finished section, or null if only the game can make it. */
	SectionCompiler.@Nullable Results compile(SectionPos section, RenderSectionRegion region, VertexSorting sorting, SectionBufferBuilderPack builders) {
		MesherLibrary library = gaveUp ? null : MesherLibrary.get();
		if (library == null) {
			return null;
		}
		try {
			Lessons lessons = this.lessons(library);
			Workspace space = SPACES.poll();
			if (space == null) {
				space = new Workspace(library);
			}
			SectionCompiler.Results results = this.compile(space, lessons, section, region, sorting, builders);
			// If there was a problem, nobody uses this one again.
			SPACES.add(space);
			return results;
		} catch (RuntimeException e) {
			if (Terrain.CHECK) {
				throw new IllegalStateException("Rust can't build the terrain", e);
			}
			gaveUp = true;
			empty(builders);
			PotentClient.LOG.error("Rust can't build the terrain. Minecraft does it from now on.", e);
			return null;
		}
	}

	private SectionCompiler.@Nullable Results compile(Workspace space, Lessons lessons, SectionPos section, RenderSectionRegion region,
			VertexSorting sorting, SectionBufferBuilderPack builders) {
		//? if >=26.1
		space.describe(section, region, this.softShadows, lessons);
		//? else
		//- space.describe(section, region, Minecraft.useAmbientOcclusion(), lessons);
		//? end
		int outcome = space.make(lessons);
		for (int turn = 0; outcome == Workspace.ASKS; turn++) {
			if (turn == MOST_QUESTIONS) {
				throw new IllegalStateException("Rust doesn't stop asking about blocks");
			}
			space.answer(lessons);
			outcome = space.make(lessons);
		}
		if (outcome != Workspace.DONE) {
			return null;
		}

		BlockPos.MutableBlockPos place = new BlockPos.MutableBlockPos();
		space.colour((where, number, index) -> {
			BlockState state = Block.stateById(number);
			move(place, section, where);
			//? if >=26.1
			if (index == FLUID) {
				BlockTintSource source = this.fluidModels.get(state.getFluidState()).tintSource();
				return source == null ? -1 : source.colorInWorld(state, region, place);
			}
			List<BlockTintSource> sources = this.colours.getTintSources(state);
			return sources.get(index).colorInWorld(state, region, place);
			//? else
			//- return index == FLUID ? BiomeColors.getAverageWaterColor(region, place) : this.colours.getColor(state, region, place, index);
			//? end
		});

		SectionCompiler.Results results = new SectionCompiler.Results();
		for (int number = 0; number < space.entities(); number++) {
			BlockEntity entity = region.getBlockEntity(move(place, section, space.entity(number)));
			//? if >=26.2
			if (entity != null) {
			//? else
			//- if (entity != null && isDrawnWithSection(entity)) {
			//? end
				results.blockEntities.add(entity);
			}
		}
		long visibility = space.visibility();
		for (int pair = 0; visibility >>> pair != 0; pair++) {
			results.visibilitySet.data.set(pair, (visibility >>> pair & 1) != 0);
		}

		for (ChunkSectionLayer layer : LAYERS) {
			int size = space.faces(layer.ordinal()) * Layer.FACE_BYTES + space.shapes(layer.ordinal()) * Layer.SHAPE_BYTES;
			space.target(layer.ordinal(), size == 0 ? 0 : builders.buffer(layer).reserve(size));
		}
		space.write(lessons);
		for (ChunkSectionLayer layer : LAYERS) {
			int vertices = space.faces(layer.ordinal()) * PrimitiveTopology.QUADS.primitiveLength;
			ByteBufferBuilder.Result bytes = vertices == 0 ? null : builders.buffer(layer).build();
			if (bytes != null) {
				MeshData mesh = new MeshData(bytes, new MeshData.DrawState(vertices, PrimitiveTopology.QUADS.indexCount(vertices),
						PrimitiveTopology.QUADS, IndexType.least(vertices)));
				if (layer == ChunkSectionLayer.TRANSLUCENT) {
					results.transparencyState = mesh.sortQuads(builders.buffer(layer), sorting, layer);
				}
				results.renderedLayers.put(layer, mesh);
			}
		}
		return results;
	}

	/** The game mustn't find anything of a section that was only made halfway. It would become a part of its own one. */
	private static void empty(SectionBufferBuilderPack builders) {
		for (ChunkSectionLayer layer : LAYERS) {
			ByteBufferBuilder.Result unfinished = builders.buffer(layer).build();
			if (unfinished != null) {
				unfinished.close();
			}
		}
		builders.discardAll();
	}

	private static BlockPos move(BlockPos.MutableBlockPos place, SectionPos section, int where) {
		return place.set(section.minBlockX() + (where & 15), section.minBlockY() + (where >> 4 & 15), section.minBlockZ() + (where >> 8));
	}
	//? if <=26.1.2
	//-
	//- /** What can be seen from far away, such as the light of a beacon, isn't bound to a section. */
	//- private static boolean isDrawnWithSection(BlockEntity entity) {
	//- 	BlockEntityRenderer<BlockEntity, ?> renderer = Minecraft.getInstance().getBlockEntityRenderDispatcher().getRenderer(entity);
	//- 	return renderer != null && !renderer.shouldRenderOffScreen();
	//- }
	//? end
}
