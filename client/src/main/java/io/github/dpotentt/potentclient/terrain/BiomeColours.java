package io.github.dpotentt.potentclient.terrain;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSpecialEffects.GrassColorModifier;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.SingleValuePalette;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.jspecify.annotations.Nullable;

/**
 * Grass, leaves and water have the colour of their biome, mixed with those of the biomes around them. The game looks at 25 places
 * for each colour. Nearly everywhere, all of them are in the same biome, and the chunks know that without looking at a single
 * place. Then there is nothing to mix, and the result is the same.
 */
public final class BiomeColours {
	/** Another mod may have its own ideas about the colours of a biome. */
	private static final boolean IS_KNOWN = Terrain.COLOURS && OtherMods.stranger(Biome.class) == null;

	private BiomeColours() {
	}

	/** Returns the only biome around a place, or null if there are several, or if that isn't clear at once. */
	public static @Nullable Holder<Biome> only(ClientLevel level, BlockPos place, int distance) {
		if (!Terrain.COLOURS) {
			return null;
		}
		int highX = last(place.getX() + distance), highZ = last(place.getZ() + distance), highY = last(place.getY());
		Holder<Biome> only = null;
		for (int x = first(place.getX() - distance); x <= highX; x++) {
			for (int z = first(place.getZ() - distance); z <= highZ; z++) {
				LevelChunk chunk = level.getChunkSource().getChunk(x, z, ChunkStatus.BIOMES, false);
				for (int y = first(place.getY()); y <= highY; y++) {
					Holder<Biome> biome = only(chunk, y);
					if (biome == null || only != null && biome != only) {
						return null;
					}
					only = biome;
				}
			}
		}
		return only;
	}

	/** The section with the first biome that matters at a place, along one axis. */
	private static int first(int place) {
		//? if >=26.4
		return SectionPos.blockToSectionCoord(place);
		//? else
		//- // A biome is four blocks wide, and the nearest one isn't always the one that counts.
		//- return place - 2 >> 4;
		//? end
	}

	private static int last(int place) {
		//? if >=26.4
		return SectionPos.blockToSectionCoord(place);
		//? else
		//- return (place - 2 >> 2) + 1 >> 2;
		//? end
	}

	/** The only biome in one section of a chunk. */
	private static @Nullable Holder<Biome> only(@Nullable LevelChunk chunk, int y) {
		if (chunk == null) {
			return null;
		}
		int section = chunk.getSectionIndexFromSectionY(Math.clamp(y, chunk.getMinSectionY(), chunk.getMaxSectionY()));
		return chunk.getSection(section).getBiomes() instanceof PalettedContainer<Holder<Biome>> biomes
				&& biomes.data.palette() instanceof SingleValuePalette<Holder<Biome>> palette ? palette.valueFor(0) : null;
	}

	/** Whether something has the same colour everywhere in a biome. Grass in swamps, for example, hasn't. */
	public static boolean isEven(ColorResolver colour, Biome biome) {
		if (!IS_KNOWN) {
			return false;
		}
		if (colour == BiomeColors.GRASS_COLOR_RESOLVER) {
			GrassColorModifier change = biome.getSpecialEffects().grassColorModifier();
			return change == GrassColorModifier.NONE || change == GrassColorModifier.DARK_FOREST;
		}
		return colour == BiomeColors.FOLIAGE_COLOR_RESOLVER || colour == BiomeColors.DRY_FOLIAGE_COLOR_RESOLVER
				|| colour == BiomeColors.WATER_COLOR_RESOLVER;
	}
}
