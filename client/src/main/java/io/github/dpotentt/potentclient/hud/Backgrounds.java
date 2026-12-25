package io.github.dpotentt.potentclient.hud;

import com.google.gson.annotations.SerializedName;
import io.github.dpotentt.potentclient.PotentClient;
import io.github.dpotentt.potentclient.ui.Texts;
import io.github.dpotentt.potentclient.ui.draw.Canvas;
import java.util.Locale;
import net.minecraft.network.chat.Component;

/** What is behind everything that Potent Client shows while playing. Each element can leave out its own as well. */
public enum Backgrounds {
	@SerializedName("rounded")
	ROUNDED,
	@SerializedName("square")
	SQUARE,
	@SerializedName("none")
	NONE;

	/** @return what the player has chosen */
	public static Backgrounds chosen() {
		Backgrounds chosen = PotentClient.settings().hudBackgrounds;
		// The file may have something that only another release knows.
		return chosen == null ? ROUNDED : chosen;
	}

	/** What one element does, whatever the others do. */
	public enum Corners {
		SAME, ROUNDED, SQUARE;

		public float radius(float round) {
			return this == SQUARE || this == SAME && chosen() == Backgrounds.SQUARE ? 0 : round;
		}
	}

	/** Draws the background of an element, or nothing if the player doesn't want any. @param radius of the corners, if they are round */
	public static void draw(Canvas canvas, float x, float y, float width, float height, float radius, Corners corners, int color) {
		if (chosen() != NONE) {
			canvas.box(x, y, width, height, corners.radius(radius), color);
		}
	}

	public Component label() {
		return Texts.of("hud.backgrounds." + this.name().toLowerCase(Locale.ROOT));
	}
}
