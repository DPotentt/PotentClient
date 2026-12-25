package io.github.dpotentt.potentclient.modules;

import java.util.List;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;

/** The shine of enchanted things. The game has two pictures for it, and gets others with the colour in them. */
final class Glint {
	private static final List<Identifier> PICTURES = List.of(Identifier.withDefaultNamespace("textures/misc/enchanted_glint_item.png"),
			Identifier.withDefaultNamespace("textures/misc/enchanted_glint_armor.png"));
	/** Each change makes both pictures new. */
	private static final int SHORTEST = 250;

	private static int shown;
	private static long since;

	private Glint() {
	}

	static boolean isShown() {
		return shown != 0;
	}

	/** @param color or 0 for the game's own */
	static void show(int color) {
		// Small steps can't be seen, but each would be work.
		int wanted = color == 0 ? 0 : color | 0xFF070707;
		if (wanted == shown || Util.getMillis() - since < SHORTEST) {
			return;
		}
		shown = wanted;
		since = Util.getMillis();
		for (Identifier picture : PICTURES) {
			if (wanted == 0) {
				Repainted.release(picture);
			} else {
				Repainted.register(picture, picture, wanted);
			}
		}
	}
}
