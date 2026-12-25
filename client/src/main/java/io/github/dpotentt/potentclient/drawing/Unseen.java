package io.github.dpotentt.potentclient.drawing;

import io.github.dpotentt.potentclient.Improvements;
//? if >=26.4
import net.minecraft.client.renderer.state.level.SkyRenderState;
import net.minecraft.util.Mth;
//? end

/** Leaves out what the game draws over the whole screen although nobody can see it. */
public final class Unseen {
	private static final boolean IS_LEFT_OUT = Improvements.isChosen("unseen");
	//? if >=26.4
	/** Sun and moon are squares in this distance, and these are half their sizes, all in blocks. */
	private static final float DISTANCE = 100, SUN = 30, MOON = 20;
	//? end

	private Unseen() {
	}

	/** In the light, the game darkens the edges of the screen by nothing at all. */
	public static boolean isVignetteNeeded(int color) {
		return !IS_LEFT_OUT || (color & 0xFFFFFF) != 0;
	}

	//? if >=26.4
	/**
	 * Below the horizon, the game covers the sky with the colour of the fog. The sky has this colour anyway where nothing else is, so
	 * that is only needed if there is something to hide.
	 */
	public static boolean isCoverNeeded(SkyRenderState sky) {
		return !IS_LEFT_OUT || sky.occluderStartAngle > 0 || sky.starBrightness > 0 || sky.sunriseAndSunsetColor.w() > 0
				|| isPartlyCovered(sky.sunAngle, SUN, sky.occluderEndAngle) || isPartlyCovered(sky.moonAngle, MOON, sky.occluderEndAngle);
	}

	public static boolean isSunNeeded(SkyRenderState sky) {
		return !IS_LEFT_OUT || !sky.hasSkyOccluder || !isCovered(sky.sunAngle, SUN, sky.occluderEndAngle);
	}

	public static boolean isMoonNeeded(SkyRenderState sky) {
		return !IS_LEFT_OUT || !sky.hasSkyOccluder || !isCovered(sky.moonAngle, MOON, sky.occluderEndAngle);
	}

	private static boolean isPartlyCovered(float angle, float size, float end) {
		float lowest = DISTANCE * Mth.cos(angle) - size * Math.abs(Mth.sin(angle));
		return lowest < 0 && !isCovered(angle, size, end);
	}

	/**
	 * Whether all of a square is below the angle from which on the cover hides everything.
	 *
	 * @param angle between the middle of the square and the point above the player, in radians
	 * @param end the angle to the horizon, in degrees
	 */
	private static boolean isCovered(float angle, float size, float end) {
		float highest = DISTANCE * Mth.cos(angle) + size * Math.abs(Mth.sin(angle));
		float corner = Mth.sqrt(DISTANCE * DISTANCE + 2 * size * size);
		return highest < 0 && highest / corner <= Mth.sin(end * Mth.DEG_TO_RAD);
	}
	//? end
}
