package io.github.dpotentt.potentclient.ui.editor;

import io.github.dpotentt.potentclient.hud.HudBox;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** Finds places for the buttons of the editor, where they hide as little of the elements as possible. */
final class Room {
	/** From the best to the worst place for what belongs into the middle: how far to the right and how far down. */
	static final float[][] MIDDLE = {{0.5f, 0.5f}, {0.5f, 0}, {0.5f, 1}, {0, 0.5f}, {1, 0.5f}, {0, 0}, {1, 0}, {0, 1}, {1, 1}};
	/** The same for what belongs into a corner. */
	static final float[][] CORNER = {{0, 1}, {1, 1}, {0, 0}, {1, 0}, {0.5f, 1}, {0.5f, 0}, {0, 0.5f}, {1, 0.5f}};
	private static final float MARGIN = 8;
	/** Hiding a little less isn't worth a worse place. */
	private static final float WORTH = 0.02f;

	private Room() {
	}

	/** @param taken can't be used at all, or nothing */
	static HudBox find(float[][] places, float width, float height, float screenWidth, float screenHeight, List<HudBox> elements,
			@Nullable HudBox taken) {
		HudBox best = new HudBox(0, 0, width, height);
		float least = Float.MAX_VALUE;
		for (float[] place : places) {
			HudBox box = new HudBox(at(place[0], width, screenWidth), at(place[1], height, screenHeight), width, height);
			if (taken != null && hidden(taken, box) > 0) {
				continue;
			}
			float hidden = 0;
			for (HudBox element : elements) {
				hidden += hidden(element, box);
			}
			if (hidden < least - WORTH) {
				best = box;
				least = hidden;
			}
		}
		return best;
	}

	private static int at(float part, float size, float screen) {
		return Math.round(MARGIN + part * (screen - size - 2 * MARGIN));
	}

	/** @return how much of the element is under something, from 0 to 1 */
	static float hidden(HudBox element, HudBox above) {
		float width = Math.min(element.right(), above.right()) - Math.max(element.left(), above.left());
		float height = Math.min(element.bottom(), above.bottom()) - Math.max(element.top(), above.top());
		return width <= 0 || height <= 0 ? 0 : width * height / (element.width() * element.height());
	}
}
