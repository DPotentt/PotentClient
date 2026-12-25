package io.github.dpotentt.potentclient.hud;

import com.google.gson.annotations.SerializedName;

/** The points of the screen that an element can belong to. It keeps its distance from there in every window. */
public enum Anchor {
	@SerializedName("top_left") TOP_LEFT,
	@SerializedName("top") TOP,
	@SerializedName("top_right") TOP_RIGHT,
	@SerializedName("left") LEFT,
	@SerializedName("center") CENTER,
	@SerializedName("right") RIGHT,
	@SerializedName("bottom_left") BOTTOM_LEFT,
	@SerializedName("bottom") BOTTOM,
	@SerializedName("bottom_right") BOTTOM_RIGHT;

	private static final Anchor[] ALL = values();

	/** @return 0 for the left side of the screen, 1 for the right side, and a half for the middle */
	float across() {
		return this.ordinal() % 3 / 2f;
	}

	/** @return 0 for the top of the screen, 1 for the bottom, and a half for the middle */
	float down() {
		return this.ordinal() / 3 / 2f;
	}

	/** @return the point that this place on the screen is closest to */
	static Anchor nearest(HudBox box, float screenWidth, float screenHeight) {
		return ALL[nearest(box.top(), box.height(), screenHeight) * 3 + nearest(box.left(), box.width(), screenWidth)];
	}

	private static int nearest(float start, float size, float screen) {
		float before = start;
		float after = screen - start - size;
		float middle = Math.abs(before - after) / 2;
		if (middle < before && middle < after) {
			return 1;
		}
		return before <= after ? 0 : 2;
	}
}
