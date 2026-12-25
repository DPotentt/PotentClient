package io.github.dpotentt.potentclient.modules;

import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.util.ARGB;
import net.minecraft.world.attribute.EnvironmentAttribute;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.ColorResolver;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.joml.Vector4f;
import org.joml.Vector4fc;
import org.jspecify.annotations.Nullable;

/** The colours of the sky, the light and the plants. */
public final class WorldLook {
	private WorldLook() {
	}

	private static @Nullable Look of(EnvironmentAttribute<?> asked) {
		if (asked == EnvironmentAttributes.SKY_COLOR) {
			return Looks.SKY;
		} else if (asked == EnvironmentAttributes.FOG_COLOR) {
			return Looks.FOG;
		} else if (asked == EnvironmentAttributes.WATER_FOG_COLOR) {
			return Looks.WATER_FOG;
		} else if (asked == EnvironmentAttributes.CLOUD_COLOR) {
			return Looks.CLOUDS;
		} else if (asked == EnvironmentAttributes.SUNRISE_SUNSET_COLOR) {
			return Looks.SUNRISE;
		} else if (asked == EnvironmentAttributes.STAR_BRIGHTNESS) {
			return Looks.STARS;
		}
		return asked == EnvironmentAttributes.SKY_LIGHT_COLOR ? Looks.LIGHT : null;
	}

	/** Called when the game wants to know something about the sky. @param value the answer; it isn't of the same kind in every version */
	public static Object change(EnvironmentAttribute<?> asked, Object value) {
		Look look = of(asked);
		if (look == null || !look.on()) {
			return value;
		}
		int color = look.color();
		return switch (value) {
			case Float number -> Math.clamp(look.number(), 0, 1);
			case Vector3fc other -> new Vector3f(ARGB.redFloat(color), ARGB.greenFloat(color), ARGB.blueFloat(color));
			// The glow at sunset comes and goes, and that is in its opacity.
			case Vector4fc other -> new Vector4f(ARGB.redFloat(color), ARGB.greenFloat(color), ARGB.blueFloat(color), ARGB.alphaFloat(color) * other.w());
			case Integer other -> look == Looks.SUNRISE || look == Looks.CLOUDS ? ARGB.multiplyAlpha(color, ARGB.alphaFloat(other)) : color | 0xFF000000;
			default -> value;
		};
	}

	/** Called for everything whose colour depends on the biome. */
	public static int plant(ColorResolver kind, int color) {
		if (kind == BiomeColors.WATER_COLOR_RESOLVER) {
			return Looks.WATER.or(color) | 0xFF000000;
		} else if (kind == BiomeColors.GRASS_COLOR_RESOLVER) {
			return Looks.GRASS.or(color) | 0xFF000000;
		}
		return kind == BiomeColors.FOLIAGE_COLOR_RESOLVER || kind == BiomeColors.DRY_FOLIAGE_COLOR_RESOLVER ? Looks.LEAVES.or(color) | 0xFF000000 : color;
	}
}
