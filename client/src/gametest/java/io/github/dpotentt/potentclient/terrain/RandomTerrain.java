package io.github.dpotentt.potentclient.terrain;

import com.mojang.blaze3d.vertex.VertexSorting;
import io.github.dpotentt.potentclient.PotentClient;
import io.github.dpotentt.potentclient.gametest.Hidden;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.Predicate;
import java.util.stream.StreamSupport;
import net.minecraft.client.Minecraft;
import net.minecraft.client.color.block.BlockColors;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
//? if >=26.1
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.block.FluidStateModelSet;
//? end
import net.minecraft.client.renderer.chunk.RenderRegionCache;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.LevelChunkSection;

/**
 * Fills sections of the world with random blocks and random light, more colorful than any real world, and lets both Rust and
 * the game make them. The results have to be the same to the last byte. Only this game knows about these blocks: the server isn't
 * told, and the world stays as it was.
 */
public final class RandomTerrain {
	/** A cube of so many sections in each direction. Around it the world stays as it is. */
	private static final int SIDE = 3, RECIPES = 7;

	private final Minecraft game;
	private final ClientLevel level;
	private final Random random;
	private final SectionPos corner;
	private final List<BlockState> all;
	private final List<BlockState> fluids;
	private final List<BlockState> shapes;
	private final List<Way> ways = new ArrayList<>();
	private final SectionBufferBuilderPack ours = new SectionBufferBuilderPack(), theirs = new SectionBufferBuilderPack();
	private int same, left;
	private long faces;

	/** Both ways to make a section, with the same settings. */
	private record Way(Mesher rust, SectionCompiler game, String name) {
	}

	private interface Recipe {
		BlockState block(int x, int y, int z);
	}

	private RandomTerrain(Minecraft game, long seed) {
		this.game = game;
		this.level = game.level;
		this.random = new Random(seed);
		SectionPos player = SectionPos.of(game.player.blockPosition());
		this.corner = SectionPos.of(player.x() - 1, 12, player.z() - 1);
		this.all = states(state -> true);
		this.fluids = states(state -> !state.getFluidState().isEmpty() || state.isAir() || state.getBlock() instanceof LeavesBlock
				|| state.is(Blocks.GLASS) || state.is(Blocks.ICE) || state.is(Blocks.STONE));
		this.shapes = states(state -> state.canOcclude() && !state.isSolidRender());
		//? if >=26.1
		for (int options = 0; options < 4; options++) {
			boolean soft = (options & 1) == 0, cutout = (options & 2) == 0;
			if (OtherMods.FABRIC_LIGHT && cutout != game.options.cutoutLeaves().get()) {
				// Fabric API goes by the setting itself.
				continue;
			}
			BlockStateModelSet models = game.getModelManager().getBlockStateModelSet();
			FluidStateModelSet fluidModels = game.getModelManager().getFluidStateModelSet();
			BlockColors colours = game.getBlockColors();
			this.ways.add(new Way(new Mesher(soft, cutout, models, fluidModels, colours),
					withoutRust(compiler(game, soft, cutout, models, fluidModels, colours)),
					(soft ? "with" : "without") + " soft shadows, " + (cutout ? "with" : "without") + " gaps in leaves"));
		}
		//? else
		//- // Both go by the settings of the game, and TerrainTest changes them.
		//- this.ways.add(new Way(new Mesher(game.getBlockRenderer(), game.getBlockColors()),
		//- 		withoutRust(new SectionCompiler(game.getBlockRenderer(), game.getBlockEntityRenderDispatcher())),
		//- 		(Minecraft.useAmbientOcclusion() ? "with" : "without") + " soft shadows, " + (game.options.cutoutLeaves().get() ? "with" : "without")
		//- 				+ " gaps in leaves"));
		//? end
	}

	//? if >=26.1
	private static SectionCompiler compiler(Minecraft game, boolean soft, boolean cutout, BlockStateModelSet models, FluidStateModelSet fluidModels,
			BlockColors colours) {
	//? end
	//? if >=26.2
		return new SectionCompiler(soft, cutout, models, fluidModels, colours);
	}
	//? elif >=26.1
	//- 	return new SectionCompiler(soft, cutout, models, fluidModels, colours, game.getBlockEntityRenderDispatcher());
	//- }
	//? end

	/** Shulker boxes and moving pistons leave everything next to them to the game. */
	private static List<BlockState> states(Predicate<BlockState> wanted) {
		return StreamSupport.stream(Block.BLOCK_STATE_REGISTRY.spliterator(), false)
				.filter(state -> !state.getBlock().hasDynamicShape() || !state.hasBlockEntity()).filter(wanted).toList();
	}

	private static SectionCompiler withoutRust(SectionCompiler compiler) {
		Hidden.set(SectionCompiler.class, compiler, "potent$mesher", null);
		return compiler;
	}

	/** Makes random sections for so many seconds, and of each kind at least one. */
	public static void check(Minecraft game, long seed, int seconds) {
		RandomTerrain terrain = new RandomTerrain(game, seed);
		long end = System.nanoTime() + seconds * 1_000_000_000L;
		int round = 0;
		while (round < RECIPES || System.nanoTime() < end) {
			terrain.round(round++);
		}
		terrain.ours.close();
		terrain.theirs.close();
		PotentClient.LOG.info("Random terrain: {} rounds, {} sections with {} faces are the same, {} were left to the game", round, terrain.same,
				terrain.faces, terrain.left);
		if (terrain.left > 0 || terrain.faces < 100_000) {
			throw new AssertionError("This should have been more, and nothing should have been left to the game");
		}
	}

	/**
	 * Lets Rust fail at the end of a section, when most of it is written already. The game has to make it then, without
	 * anything of the first try.
	 */
	public static void fail(Minecraft game, long seed) {
		if (Terrain.CHECK) {
			// Every failure ends the game then.
			return;
		}
		RandomTerrain terrain = new RandomTerrain(game, seed);
		terrain.fill("all blocks", (x, y, z) -> terrain.any(terrain.all));
		SectionPos section = terrain.corner.offset(1, 1, 1);
		RenderSectionRegion region = new RenderRegionCache().createRegion(terrain.level, section.asLong());
		Way way = terrain.ways.getFirst();
		int[] turns = {0};
		VertexSorting sorting = faces -> {
			if (turns[0]++ == 0) {
				throw new IllegalStateException("This is only a test");
			}
			return VertexSorting.DISTANCE_TO_ORIGIN.sort(faces);
		};
		SectionCompiler.Results ours = Mesher.compile(way.rust, section, region, sorting, terrain.ours,
				() -> way.game.compile(section, region, sorting, terrain.ours));
		boolean gaveUp = Mesher.gaveUp;
		Mesher.gaveUp = false;
		SectionCompiler.Results theirs = way.game.compile(section, region, VertexSorting.DISTANCE_TO_ORIGIN, terrain.theirs);
		String difference = Trial.difference(ours, theirs, section, region);
		if (turns[0] != 2 || !gaveUp || difference != null) {
			throw new AssertionError("After a failure (" + turns[0] + " turns, " + (gaveUp ? "gave up" : "went on") + "): " + difference);
		}
		ours.release();
		theirs.release();
		terrain.ours.close();
		terrain.theirs.close();
		PotentClient.LOG.info("Random terrain: the game takes over after a failure");
	}

	private void round(int round) {
		String recipe = this.fill(round);
		String light = this.shine(round / 2);
		RenderRegionCache cache = new RenderRegionCache();
		// The one in the middle, and two others that have the real world next to them.
		for (int number : new int[] {13, this.random.nextInt(13), 14 + this.random.nextInt(13)}) {
			SectionPos section = this.corner.offset(number % SIDE, number / SIDE % SIDE, number / SIDE / SIDE);
			Way way = this.ways.get(this.random.nextInt(this.ways.size()));
			RenderSectionRegion region = cache.createRegion(this.level, section.asLong());
			VertexSorting sorting = VertexSorting.byDistance(this.random.nextFloat() * 40 - 12, this.random.nextFloat() * 40 - 12,
					this.random.nextFloat() * 40 - 12);
			SectionCompiler.Results ours = way.rust.compile(section, region, sorting, this.ours);
			if (ours == null) {
				this.left++;
				continue;
			}
			SectionCompiler.Results theirs = way.game.compile(section, region, sorting, this.theirs);
			String difference = Trial.difference(ours, theirs, section, region);
			if (difference != null) {
				throw new AssertionError("Round " + round + ", " + recipe + ", " + light + ", " + way.name + ", section " + number + ": " + difference);
			}
			this.same++;
			theirs.renderedLayers.values().forEach(mesh -> this.faces += mesh.drawState().vertexCount() / 4);
			ours.release();
			theirs.release();
			this.ours.clearAll();
			this.theirs.clearAll();
		}
	}

	private BlockState any(List<BlockState> states) {
		return states.get(this.random.nextInt(states.size()));
	}

	private String fill(int round) {
		BlockState air = Blocks.AIR.defaultBlockState(), stone = Blocks.STONE.defaultBlockState();
		// Up to so many that the game doesn't keep a list of them any more.
		int count = 1 + this.random.nextInt(1 << this.random.nextInt(9));
		List<BlockState> source = this.random.nextInt(3) == 0 ? this.fluids : this.all;
		List<BlockState> few = this.random.ints(count).mapToObj(unused -> this.any(source)).toList();
		return switch (round % RECIPES) {
			case 0 -> this.fill("all blocks", (x, y, z) -> this.any(this.all));
			case 1 -> this.fill(count + " different blocks", (x, y, z) -> this.any(few));
			case 2 -> this.fill("fluids", (x, y, z) -> this.any(this.fluids));
			case 3 -> this.fill("mostly air", (x, y, z) -> this.random.nextInt(8) == 0 ? this.any(this.all) : air);
			case 4 -> this.fill("mostly stone", (x, y, z) -> this.random.nextInt(6) == 0 ? this.any(this.all) : stone);
			case 5 -> this.fill(count + " different blocks in layers", (x, y, z) -> few.get((y + (x + z) / 9) % count));
			default -> this.fill("blocks with odd shapes", (x, y, z) -> this.random.nextInt(3) == 0 ? air : this.any(this.shapes));
		};
	}

	private String fill(String name, Recipe recipe) {
		for (int number = 0; number < SIDE * SIDE * SIDE; number++) {
			SectionPos place = this.corner.offset(number % SIDE, number / SIDE % SIDE, number / SIDE / SIDE);
			LevelChunkSection section = this.level.getChunk(place.x(), place.z()).getSection(this.level.getSectionIndexFromSectionY(place.y()));
			for (int block = 0; block < 4096; block++) {
				int x = block & 15, y = block >> 8, z = block >> 4 & 15;
				section.setBlockState(x, y, z, recipe.block(place.minBlockX() + x & 0xFF, place.minBlockY() + y, place.minBlockZ() + z & 0xFF), false);
			}
		}
		return name;
	}

	private String shine(int kind) {
		var engine = this.level.getLightEngine();
		String name = switch (kind % 4) {
			case 0 -> "random light";
			case 1 -> "bright and dark places";
			case 2 -> "even light";
			default -> "faint light";
		};
		for (int number = 0; number < SIDE * SIDE * SIDE; number++) {
			SectionPos place = this.corner.offset(number % SIDE, number / SIDE % SIDE, number / SIDE / SIDE);
			engine.updateSectionStatus(place, false);
			for (LightLayer layer : LightLayer.values()) {
				byte[] light = new byte[DataLayer.SIZE];
				this.random.nextBytes(light);
				for (int i = 0; i < light.length; i++) {
					light[i] = switch (kind % 4) {
						case 0 -> light[i];
						case 1 -> (byte) ((light[i] & 1) * 0x0F | (light[i] >> 1 & 1) * 0xF0);
						default -> (byte) (light[i] & 0x33);
					};
				}
				engine.queueSectionData(layer, place, kind % 4 == 2 ? new DataLayer(this.random.nextInt(16)) : new DataLayer(light));
			}
		}
		engine.runLightUpdates();
		return name;
	}
}
