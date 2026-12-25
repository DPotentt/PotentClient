package io.github.dpotentt.potentclient.hud;

import org.jspecify.annotations.Nullable;

/**
 * Where an element is, how large it is, and whether it is shown at all.
 *
 * @param anchor the point of the screen that it belongs to
 * @param x      how far it is from there in GUI pixels; below 0 for the way to the left
 * @param y      the same downwards; below 0 for the way up
 * @param scale  1 is its normal size
 */
public record Spot(Anchor anchor, float x, float y, float scale, boolean visible) {
	public static final float SMALLEST = 0.5f;
	public static final float LARGEST = 3;

	/** The place of an element that the player has never moved. */
	public static Spot at(Anchor anchor, float x, float y) {
		return new Spot(anchor, x, y, 1, true);
	}

	public Spot shown(boolean on) {
		return new Spot(this.anchor, this.x, this.y, this.scale, on);
	}

	/** The same place in another size. It grows away from its anchor. */
	public Spot scaled(float to) {
		return new Spot(this.anchor, this.x, this.y, round(Math.clamp(to, SMALLEST, LARGEST)), this.visible);
	}

	/** Where that is on a screen of this size. In a small window it moves inwards, so that it can still be seen. */
	public HudBox box(HudSize size, float screenWidth, float screenHeight) {
		float width = size.width() * this.scale;
		float height = size.height() * this.scale;
		return new HudBox(place(this.anchor.across(), this.x, width, screenWidth),
				place(this.anchor.down(), this.y, height, screenHeight), width, height);
	}

	private static float place(float part, float offset, float size, float screen) {
		float room = screen - size;
		return Math.clamp(part * room + offset, 0, Math.max(0, room));
	}

	/** @param box where it should be on a screen of this size; from now on it belongs to the closest anchor */
	public Spot movedTo(HudBox box, float screenWidth, float screenHeight) {
		Anchor to = Anchor.nearest(box, screenWidth, screenHeight);
		return new Spot(to, round(box.left() - to.across() * (screenWidth - box.width())),
				round(box.top() - to.down() * (screenHeight - box.height())), this.scale, this.visible);
	}

	/** Fine enough for every GUI scale, and short in the file. */
	private static float round(float value) {
		return Math.round(value * 100) / 100f;
	}

	/** Makes sure of what comes from a file. @return nothing if it can't be used */
	static @Nullable Spot checked(@Nullable Spot spot) {
		if (spot == null || spot.anchor == null || !Float.isFinite(spot.x) || !Float.isFinite(spot.y) || !(spot.scale > 0)) {
			return null;
		}
		return spot.scaled(spot.scale);
	}
}
