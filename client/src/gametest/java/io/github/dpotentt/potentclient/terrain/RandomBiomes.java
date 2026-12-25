package io.github.dpotentt.potentclient.terrain;

import io.github.dpotentt.potentclient.PotentClient;
import io.github.dpotentt.potentclient.gametest.Hidden;
import java.util.List;
import java.util.Random;
import java.util.stream.StreamSupport;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.util.ARGB;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;

/**
 * Gives the chunks random biomes, and looks whether their colours are still mixed as the game does it. Only this game knows about
 * these biomes, and the world stays as it was.
 */
public final class RandomBiomes {
	private static final int PLACES = 50_000;
	/** Of a section, in biomes. */
	//? if >=26.4
	private static final int WIDTH = 16;
	//? else
	//- private static final int WIDTH = 4;
	//? end
	/** The last one is like one of another mod: nobody knows that it isn't the same everywhere. */
	private static final List<ColorResolver> COLOURS = List.of(BiomeColors.GRASS_COLOR_RESOLVER, BiomeColors.FOLIAGE_COLOR_RESOLVER,
			BiomeColors.DRY_FOLIAGE_COLOR_RESOLVER, BiomeColors.WATER_COLOR_RESOLVER, (biome, x, z) -> biome.getWaterColor() ^ (int) x & 0xF);

	private RandomBiomes() {
	}

	public static void check(Minecraft game, long seed) {
		ClientLevel level = game.level;
		Random random = new Random(seed);
		ChunkPos middle = game.player.chunkPosition();
		fill(level, middle, random);
		int before = game.options.biomeBlendRadius().get(), alone = 0;
		for (int distance : new int[] {0, 1, 2, 7}) {
			game.options.biomeBlendRadius().set(distance);
			for (int i = 0; i < PLACES; i++) {
				BlockPos place = new BlockPos(middle.getMinBlockX() - 8 + random.nextInt(32), level.getMinY() - 4 + random.nextInt(level.getHeight() + 8),
						middle.getMinBlockZ() - 8 + random.nextInt(32));
				int number = random.nextInt(COLOURS.size());
				int ours = level.calculateBlockTint(place, COLOURS.get(number)), theirs = mix(level, place, COLOURS.get(number), distance);
				if (ours != theirs) {
					throw new AssertionError("Colour " + number + " at " + place.toShortString() + " with distance " + distance + " is "
							+ Integer.toHexString(ours) + " instead of " + Integer.toHexString(theirs));
				}
				alone += distance > 0 && BiomeColours.only(level, place, distance) != null ? 1 : 0;
			}
		}
		game.options.biomeBlendRadius().set(before);
		PotentClient.LOG.info("Random biomes: all colours are the same, {} of {} from a single biome", alone, 3 * PLACES);
		if (alone < PLACES / 2 || alone > 2 * PLACES) {
			throw new AssertionError("These biomes don't say much about the shortcut");
		}
	}

	private static void fill(ClientLevel level, ChunkPos middle, Random random) {
		var registry = level.registryAccess().lookupOrThrow(Registries.BIOME).asHolderIdMap();
		List<Holder<Biome>> biomes = StreamSupport.stream(registry.spliterator(), false).toList();
		var strategy = level.palettedContainerFactory().biomeStrategy();
		for (int number = 0; number < level.getSectionsCount(); number++) {
			// Usually the same around, as in a real world.
			Holder<Biome> usual = biomes.get(random.nextInt(biomes.size()));
			for (ChunkPos chunk : ChunkPos.rangeClosed(middle, 1).toList()) {
				Holder<Biome> first = random.nextInt(4) == 0 ? biomes.get(random.nextInt(biomes.size())) : usual;
				PalettedContainer<Holder<Biome>> container = new PalettedContainer<>(first, strategy);
				if (random.nextInt(5) == 0) {
					for (int i = 0; i < 200; i++) {
						container.set(random.nextInt(WIDTH), random.nextInt(WIDTH), random.nextInt(WIDTH), biomes.get(random.nextInt(biomes.size())));
					}
				}
				Hidden.set(LevelChunkSection.class, level.getChunk(chunk.x(), chunk.z()).getSection(number), "biomes", container);
			}
		}
	}

	/** As the game does it, without anything clever. */
	private static int mix(ClientLevel level, BlockPos place, ColorResolver resolver, int distance) {
		int red = 0, green = 0, blue = 0, count = (2 * distance + 1) * (2 * distance + 1);
		for (int x = place.getX() - distance; x <= place.getX() + distance; x++) {
			for (int z = place.getZ() - distance; z <= place.getZ() + distance; z++) {
				int colour = resolver.getColor(level.getBiome(new BlockPos(x, place.getY(), z)).value(), x, z);
				if (distance == 0) {
					return colour;
				}
				red += ARGB.red(colour);
				green += ARGB.green(colour);
				blue += ARGB.blue(colour);
			}
		}
		//? if >=26.1
		return ARGB.color(red / count, green / count, blue / count);
		//? else
		//- return ARGB.color(0, red / count, green / count, blue / count);
		//? end
	}
}
