package io.github.dpotentt.potentclient.terrain;

import io.github.dpotentt.potentclient.PotentClient;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.lang.ref.Cleaner;
import java.util.BitSet;
import java.util.List;
import java.util.stream.Stream;
import net.minecraft.client.color.block.BlockColors;
import net.minecraft.client.renderer.block.FluidRenderer;
//? if >=26.1
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.block.FluidModel;
import net.minecraft.client.renderer.block.FluidStateModelSet;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
//? else
//- import java.util.Map;
//- import net.minecraft.client.renderer.ItemBlockRenderTypes;
//- import net.minecraft.client.renderer.block.BlockRenderDispatcher;
//- import net.minecraft.core.registries.BuiltInRegistries;
//- import net.minecraft.tags.FluidTags;
//? end
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.block.dispatch.SingleVariant;
import net.minecraft.client.renderer.block.dispatch.WeightedVariants;
import net.minecraft.client.renderer.block.dispatch.multipart.MultiPartModel;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.SimpleModelWrapper;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.client.resources.model.geometry.QuadCollection;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.util.random.Weighted;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.IceBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Vector3fc;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;
import org.slf4j.event.Level;

/**
 * Tells Rust what blocks look like and how they behave, one state of a block at a time, when it is seen for the first time.
 * The other side is {@code renderer/terrain/src/facts.rs}, which has the same numbers.
 *
 * <p>What a block does may be different from what the game's own blocks do, if it comes from another mod. Wherever that could
 * change the picture, it is found out here, and then the game's own code makes the sections with this block.
 */
final class Lessons {
	private static final int FACES = 1, PART = 2, MODEL = 3, STATE = 4, FLUID = 5, PAIR = 6, SIDE = 7, ANGLES = 8;
	private static final int MODEL_PART = 0, MODEL_CHOICE = 1, MODEL_ALL = 2, MODEL_NOTHING = 3;
	private static final int AIR = 1 << 1, COVERS = 1 << 2, HAS_ENTITY = 1 << 3, HAS_MODEL = 1 << 4, LETS_LIGHT_THROUGH = 1 << 5, GLOWS = 1 << 6,
			FULL = 1 << 7, NO_OWN_RULE = 1 << 8, OVERLAY = 1 << 9, HOLDS_FLUID = 1 << 10, BLOCKS_FLOW = 1 << 11, STICKY_NORTH = 1 << 12,
			ONLY_JAVA = 1 << 16, ONLY_SIDES = 1 << 17;
	private static final int NOTHING = 0, EVERYTHING = 1, SOMETHING = 2;
	/** A face is as bright as faces in its direction are. */
	private static final int OWN_SHADING = 6;
	/** The kinds of questions. */
	private static final int ASKS_PAIR = 0;

	private static final int UNKNOWN = -1;
	private static final Direction[] DIRECTIONS = Direction.values();
	private static final VarHandle FLAGS = MethodHandles.arrayElementVarHandle(boolean[].class);
	private static final Cleaner CLEANER = Cleaner.create();
	/** Where the formulas are tried that Rust uses for what depends on the place. */
	private static final BlockPos[] TRIALS = {new BlockPos(0, 0, 0), new BlockPos(7, 70, -13), new BlockPos(-1234, -61, 987), new BlockPos(29_999_983, 319, -29_999_979),
			new BlockPos(5, 5, 5), new BlockPos(-3, 12, 1_000_003)};

	//? if >=26.1
	private final BlockStateModelSet models;
	private final FluidStateModelSet fluidModels;
	private final boolean cutoutLeaves;
	//? else
	//- private final BlockRenderDispatcher blocks;
	//- /** What counted when this was made. */
	//- private final Map<BlockState, BlockStateModel> models;
	//- private final LiquidBlockRenderer fluidPictures;
	//- private final boolean cutoutLeaves;
	//? end
	private final BlockColors colours;
	private final MesherLibrary library;
	private final long terrain;

	/** Which states Rust knows. */
	private final boolean[] known = new boolean[Block.BLOCK_STATE_REGISTRY.size()];
	/** What will be told next. */
	private final IntArrayList words = new IntArrayList();
	private final Object2IntOpenHashMap<Shape> faces = numbers();
	/** Models, or parts of them, whose faces all go to one layer, for each layer, and at the end those whose faces decide for themselves. */
	private final List<Reference2IntOpenHashMap<Object>> parts = forEachLayer(), positions = forEachLayer();
	private int partCount;
	private final Reference2IntOpenHashMap<FluidState> fluids = references();
	private final Reference2IntOpenHashMap<Fluid> fluidKinds = references();
	/** Which models have faces that aren't on any side of their block, by their position. */
	private final BitSet inside = new BitSet();
	private int modelWords;

	/** A face is a different one if it goes into a different layer. */
	private record Shape(BakedQuad quad, int layer) {
	}

	//? if >=26.1
	Lessons(MesherLibrary library, BlockStateModelSet models, FluidStateModelSet fluidModels, BlockColors colours, boolean cutoutLeaves) {
		this.models = models;
		this.fluidModels = fluidModels;
		this.cutoutLeaves = cutoutLeaves;
	//? else
	//- Lessons(MesherLibrary library, BlockRenderDispatcher blocks, BlockColors colours) {
	//- 	this.blocks = blocks;
	//- 	this.models = blocks.getBlockModelShaper().modelByStateCache;
	//- 	this.fluidPictures = java.util.Objects.requireNonNull(blocks.liquidBlockRenderer);
	//- 	this.cutoutLeaves = ItemBlockRenderTypes.cutoutLeaves;
	//? end
		this.library = library;
		this.colours = colours;
		long terrain = library.openTerrain();
		this.terrain = terrain;
		CLEANER.register(this, () -> library.closeTerrain(terrain));
		this.tellAngles();
		// Rust takes it for granted that this is number 0.
		this.number(Blocks.AIR.defaultBlockState());
	}

	//? if <=1.21.11
	//- /** The game keeps its section compiler when it loads other resources or when an option changes. */
	//- boolean isOutdated() {
	//- 	return this.models != this.blocks.getBlockModelShaper().modelByStateCache || this.fluidPictures != this.blocks.liquidBlockRenderer
	//- 			|| this.cutoutLeaves != ItemBlockRenderTypes.cutoutLeaves;
	//- }
	//-
	//? end
	private static List<Reference2IntOpenHashMap<Object>> forEachLayer() {
		return Stream.generate(Lessons::<Object>references).limit(ChunkSectionLayer.values().length + 1).toList();
	}

	private static <T> Object2IntOpenHashMap<T> numbers() {
		Object2IntOpenHashMap<T> numbers = new Object2IntOpenHashMap<>();
		numbers.defaultReturnValue(UNKNOWN);
		return numbers;
	}

	private static <T> Reference2IntOpenHashMap<T> references() {
		Reference2IntOpenHashMap<T> numbers = new Reference2IntOpenHashMap<>();
		numbers.defaultReturnValue(UNKNOWN);
		return numbers;
	}

	long terrain() {
		return this.terrain;
	}

	/** The state's number. When this returns, Rust knows about it. */
	int number(BlockState state) {
		int number = ((Numbered) state).potent$number();
		if (!(boolean) FLAGS.getAcquire(this.known, number)) {
			this.introduce(state, number);
		}
		return number;
	}

	private synchronized void introduce(BlockState state, int number) {
		if (!this.known[number]) {
			this.tellState(state, number);
			this.tell();
			FLAGS.setRelease(this.known, number, true);
		}
	}

	/** Hands over what was collected. */
	synchronized void tell() {
		int count = this.words.size();
		if (count == 0) {
			return;
		}
		long memory = MemoryUtil.nmemAllocChecked(4L * count);
		try {
			MemoryUtil.memIntBuffer(memory, count).put(this.words.elements(), 0, count);
			this.words.clear();
			this.library.learn(this.terrain, memory, count);
		} finally {
			MemoryUtil.nmemFree(memory);
		}
	}

	/** Finds out what Rust wants to know. {@link #tell} has to follow. */
	synchronized void answer(int kind, int state, int other, int direction) {
		Direction side = DIRECTIONS[direction];
		if (kind == ASKS_PAIR) {
			this.add(PAIR, state, other, direction, Block.shouldRenderFace(Block.stateById(state), Block.stateById(other), side) ? 1 : 0);
		} else {
			float height = Float.intBitsToFloat(other);
			this.add(SIDE, state, direction, other, FluidRenderer.isFaceOccludedByState(side, height, Block.stateById(state)) ? 1 : 0);
		}
	}

	private void add(int... words) {
		this.words.addElements(this.words.size(), words);
	}

	/** Has its own name, because {@code add(1)} would choose this one. */
	private void addFloat(float value) {
		this.words.add(Float.floatToRawIntBits(value));
	}

	private void addDouble(double value) {
		long bits = Double.doubleToRawLongBits(value);
		this.add((int) bits, (int) (bits >>> 32));
	}

	private void tellAngles() {
		// Whether the nearest number of the table counts.
		//? if >=26.4
		this.add(ANGLES, 1);
		//? else
		//- this.add(ANGLES, 0);
		//? end
		for (float value : Mth.SIN) {
			this.addFloat(value);
		}
		for (double value : Mth.ASIN_TAB) {
			this.addDouble(value);
		}
		for (double value : Mth.COS_TAB) {
			this.addDouble(value);
		}
	}

	/** The deprecated method is what the game's own code asks. */
	@SuppressWarnings("deprecation")
	private void tellState(BlockState state, int number) {
		Block block = state.getBlock();
		boolean onlyJava = dependsOnPlace(state) || isChanged(block, "getShadeBrightness") || isChanged(block, "getSeed")
				|| OtherMods.colours(state);
		int flags = 0;
		flags |= state.isAir() ? AIR : 0;
		flags |= state.isSolidRender() ? COVERS : 0;
		flags |= state.hasBlockEntity() ? HAS_ENTITY : 0;
		flags |= state.isLightPermeable() ? LETS_LIGHT_THROUGH : 0;
		flags |= state.emissiveRendering() ? GLOWS : 0;
		flags |= declares(block, "skipRendering") ? 0 : NO_OWN_RULE;
		flags |= OtherMods.hasOverlay(block) ? OVERLAY : 0;
		flags |= state.isSolid() ? HOLDS_FLUID : 0;
		flags |= state.is(BlockTags.BLOCKS_FLUID_FLOW) ? BLOCKS_FLOW : 0;
		float shade = 1;
		if (!onlyJava) {
			flags |= state.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO) ? FULL : 0;
			shade = state.getShadeBrightness(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
			for (Direction direction : Direction.Plane.HORIZONTAL) {
				boolean sticky = !(block instanceof IceBlock) && state.isFaceSturdy(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, direction);
				flags |= sticky ? STICKY_NORTH << direction.ordinal() - Direction.NORTH.ordinal() : 0;
			}
		}

		int fluid = 0;
		if (!state.getFluidState().isEmpty()) {
			fluid = this.fluid(state.getFluidState());
			onlyJava |= fluid == UNKNOWN;
		}
		int model = 0, seed = 0, offset = 0;
		if (state.getRenderShape() == RenderShape.MODEL) {
			flags |= HAS_MODEL;
			//? if >=26.1
			model = this.model(this.models.get(state), ModelBlockRenderer.forceOpaque(this.cutoutLeaves, state) ? ChunkSectionLayer.SOLID : null);
			//? else
			//- model = this.model(this.blocks.getBlockModel(state), ItemBlockRenderTypes.getChunkRenderType(state));
			//? end
			seed = seed(state);
			offset = offset(state, block);
			onlyJava |= model == UNKNOWN || seed == UNKNOWN || offset == UNKNOWN;
		}
		boolean onlySides = !onlyJava && fluid == 0 && !state.hasBlockEntity() && ((flags & HAS_MODEL) == 0 || !this.inside.get(model));
		flags |= onlySides ? ONLY_SIDES : 0;
		flags |= onlyJava ? ONLY_JAVA : 0;

		int[] covers = new int[2];
		for (Direction direction : DIRECTIONS) {
			VoxelShape shape = state.getFaceOcclusionShape(direction);
			int cover = shape == Shapes.empty() ? NOTHING : shape == Shapes.block() ? EVERYTHING : SOMETHING;
			covers[direction.ordinal() / 4] |= cover << 8 * (direction.ordinal() % 4);
		}
		this.add(STATE, number, flags, state.getLightEmission());
		this.addFloat(shade);
		this.add(covers[0], covers[1], Math.max(offset, 0), Math.max(fluid, 0));
		this.addFloat(block.getMaxHorizontalOffset());
		this.addFloat(block.getMaxVerticalOffset());
		//? if >=26.1
		int tints = this.colours.getTintSources(state).size();
		//? else
		//- // The block's own code finds out which ones there really are.
		//- int tints = this.colours.blockColors.byId(BuiltInRegistries.BLOCK.getId(block)) == null ? 0 : Byte.MAX_VALUE;
		//? end
		this.add(Math.max(seed, 0), tints, Math.max(model, 0));
		if (onlyJava) {
			PotentClient.LOG.atLevel(Terrain.TIMES ? Level.INFO : Level.DEBUG).log("Terrain: sections with {} are left to the game", state);
		}
	}

	/**
	 * Whether the block's shape can be another one in each place, and not only moved a little. For the game's own blocks, that
	 * needs something in this place that remembers the shape: shulker boxes open, and pistons move other blocks.
	 */
	private static boolean dependsOnPlace(BlockState state) {
		Block block = state.getBlock();
		return block.hasDynamicShape() && (state.hasBlockEntity() || !isFromGame(block.getClass()));
	}

	private static boolean isFromGame(@Nullable Class<?> type) {
		return type != null && type.getName().startsWith("net.minecraft.");
	}

	/** Whether some other mod's block has its own idea of something that Rust only asks once. */
	private static boolean isChanged(Block block, String method) {
		return !isFromGame(owner(block, method));
	}

	private static boolean declares(Block block, String method) {
		return owner(block, method) != BlockBehaviour.class;
	}

	/** The class whose method with this name counts for the block. */
	private static @Nullable Class<?> owner(Block block, String name) {
		for (Class<?> type = block.getClass(); type != null; type = type.getSuperclass()) {
			for (var method : type.getDeclaredMethods()) {
				if (method.getName().equals(name) && !method.isBridge()) {
					return type;
				}
			}
		}
		return null;
	}

	/** Which block's place decides on the look, as three signed bytes. Usually it's the block itself. */
	@SuppressWarnings("deprecation")
	private static int seed(BlockState state) {
		int[][] steps = {{0, 0, 0}, {0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}};
		next: for (int[] step : steps) {
			for (BlockPos place : TRIALS) {
				if (state.getSeed(place) != Mth.getSeed(place.getX() + step[0], place.getY() + step[1], place.getZ() + step[2])) {
					continue next;
				}
			}
			return step[0] & 0xFF | (step[1] & 0xFF) << 8 | (step[2] & 0xFF) << 16;
		}
		return UNKNOWN;
	}

	/** 0: in the middle. 1: moved sideways. 2: also down. */
	@SuppressWarnings("deprecation")
	private static int offset(BlockState state, Block block) {
		if (!state.hasOffsetFunction()) {
			return 0;
		}
		next: for (int kind = 1; kind <= 2; kind++) {
			for (BlockPos place : TRIALS) {
				long seed = Mth.getSeed(place.getX(), 0, place.getZ());
				double sideways = block.getMaxHorizontalOffset();
				double x = Math.clamp(((seed & 15) / 15.0F - 0.5) * 0.5, -sideways, sideways);
				double y = kind == 1 ? 0 : ((seed >> 4 & 15) / 15.0F - 1.0) * block.getMaxVerticalOffset();
				double z = Math.clamp(((seed >> 8 & 15) / 15.0F - 0.5) * 0.5, -sideways, sideways);
				if (!state.getOffset(place).equals(new Vec3(x, y, z))) {
					continue next;
				}
			}
			return kind;
		}
		return UNKNOWN;
	}

	/** Returns the number of the fluid's state, which begins with 1. */
	private int fluid(FluidState state) {
		int number = this.fluids.getInt(state);
		if (number != UNKNOWN) {
			return number;
		}
		if (!(state.getType() instanceof FlowingFluid type) || !isFromGame(type.getClass()) || OtherMods.draws(type)) {
			return UNKNOWN;
		}
		int kind = this.fluidKinds.computeIfAbsent(type, unused -> this.fluidKinds.size() + 1);
		//? if >=26.1
		FluidModel model = this.fluidModels.get(state);
		TextureAtlasSprite overlay = model.overlayMaterial() == null ? null : model.overlayMaterial().sprite();
		this.add(FLUID, kind);
		this.addFloat(state.getOwnHeight());
		this.add(state.isFalling() ? 1 : 0, model.layer().ordinal(),
				model.tintSource() == null ? 0 : 1, overlay == null ? 0 : 1);
		this.addSprite(model.stillMaterial().sprite());
		this.addSprite(model.flowingMaterial().sprite());
		this.addSprite(overlay == null ? model.flowingMaterial().sprite() : overlay);
		//? else
		//- LiquidBlockRenderer game = this.fluidPictures;
		//- boolean isLava = state.is(FluidTags.LAVA);
		//- this.add(FLUID, kind);
		//- this.addFloat(state.getOwnHeight());
		//- this.add(state.getValue(FlowingFluid.FALLING) ? 1 : 0, ItemBlockRenderTypes.getRenderLayer(state).ordinal(), isLava ? 0 : 1, isLava ? 0 : 1);
		//- this.addSprite(isLava ? game.lavaStill : game.waterStill);
		//- this.addSprite(isLava ? game.lavaFlowing : game.waterFlowing);
		//- this.addSprite(isLava ? game.lavaFlowing : game.waterOverlay);
		//? end
		number = this.fluids.size() + 1;
		this.fluids.put(state, number);
		return number;
	}

	private void addSprite(TextureAtlasSprite sprite) {
		this.addFloat(sprite.getU0());
		this.addFloat(sprite.getU1());
		this.addFloat(sprite.getV0());
		this.addFloat(sprite.getV1());
	}

	/**
	 * Returns the model's position, or {@link #UNKNOWN} if it's of a kind that only its own code understands.
	 *
	 * @param layer where all of its faces go, whatever they say themselves, or null if they decide
	 */
	private int model(BlockStateModel model, @Nullable ChunkSectionLayer layer) {
		Reference2IntOpenHashMap<Object> positions = of(this.positions, layer);
		int position = positions.getInt(model);
		if (position != UNKNOWN) {
			return position;
		}
		IntArrayList words = new IntArrayList();
		boolean inside = false;
		if (model.getClass() == SingleVariant.class) {
			int part = this.part(((SingleVariant) model).model, layer);
			if (part == UNKNOWN) {
				return UNKNOWN;
			}
			inside = !((SingleVariant) model).model.getQuads(null).isEmpty();
			words.add(MODEL_PART);
			words.add(part);
		} else if (model.getClass() == WeightedVariants.class) {
			List<Weighted<BlockStateModel>> choices = ((WeightedVariants) model).list.unwrap();
			int sum = 0;
			for (Weighted<BlockStateModel> choice : choices) {
				int position1 = this.model(choice.value(), layer);
				if (position1 == UNKNOWN) {
					return UNKNOWN;
				}
				sum += choice.weight();
				inside |= this.inside.get(position1);
				words.add(sum);
				words.add(position1);
			}
			words.addElements(0, new int[] {MODEL_CHOICE, sum, choices.size()});
		} else if (model.getClass() == MultiPartModel.class) {
			MultiPartModel all = (MultiPartModel) model;
			List<BlockStateModel> models = all.shared.selectModels(all.blockState);
			words.add(MODEL_ALL);
			words.add(models.size());
			for (BlockStateModel each : models) {
				int position1 = this.model(each, layer);
				if (position1 == UNKNOWN) {
					return UNKNOWN;
				}
				inside |= this.inside.get(position1);
				words.add(position1);
			}
		} else {
			return UNKNOWN;
		}
		position = this.modelWords;
		this.modelWords += words.size();
		this.add(MODEL, words.size());
		this.words.addAll(words);
		this.inside.set(position, inside);
		positions.put(model, position);
		return position;
	}

	private static <T> T of(List<T> forEachLayer, @Nullable ChunkSectionLayer layer) {
		return forEachLayer.get(layer == null ? forEachLayer.size() - 1 : layer.ordinal());
	}

	/** Returns the part's number, or {@link #UNKNOWN}. */
	private int part(BlockStateModelPart part, @Nullable ChunkSectionLayer layer) {
		Reference2IntOpenHashMap<Object> parts = of(this.parts, layer);
		int number = parts.getInt(part);
		if (number != UNKNOWN) {
			return number;
		}
		// Fabric API lets other mods put more into a model than faces.
		if (part.getClass() != SimpleModelWrapper.class || ((SimpleModelWrapper) part).quads().getClass() != QuadCollection.class) {
			return UNKNOWN;
		}
		IntArrayList words = new IntArrayList();
		words.add(part.useAmbientOcclusion() ? 1 : 0);
		for (int side = 0; side <= DIRECTIONS.length; side++) {
			List<BakedQuad> quads = part.getQuads(side < DIRECTIONS.length ? DIRECTIONS[side] : null);
			words.add(quads.size());
			for (BakedQuad quad : quads) {
				words.add(this.face(quad, layer));
			}
		}
		this.words.add(PART);
		this.words.addAll(words);
		number = this.partCount++;
		parts.put(part, number);
		return number;
	}

	//? if >=26.1
	private int face(BakedQuad quad, @Nullable ChunkSectionLayer forced) {
		BakedQuad.MaterialInfo material = quad.materialInfo();
		int layer = (forced == null ? material.layer() : forced).ordinal();
	//? else
	//- private int face(BakedQuad material, ChunkSectionLayer forced) {
	//- 	BakedQuad quad = material;
	//- 	int layer = forced.ordinal();
	//? end
		Shape shape = new Shape(quad, layer);
		int number = this.faces.getInt(shape);
		if (number != UNKNOWN) {
			return number;
		}
		this.add(FACES, 1);
		for (int corner = 0; corner < BakedQuad.VERTEX_COUNT; corner++) {
			Vector3fc place = quad.position(corner);
			this.addFloat(place.x());
			this.addFloat(place.y());
			this.addFloat(place.z());
			long picture = quad.packedUV(corner);
			this.add((int) picture, (int) (picture >>> 32), 0, 0, 0);
		}
		//? if >=26.3
		Direction shading = material.shadeDirectionOverride();
		//? else
		//- Direction shading = material.shade() ? null : Direction.UP;
		//? end
		this.add(quad.direction().ordinal(), layer, material.tintIndex(), shading == null ? OWN_SHADING : shading.ordinal(), material.lightEmission());
		number = this.faces.size();
		this.faces.put(shape, number);
		return number;
	}
}
