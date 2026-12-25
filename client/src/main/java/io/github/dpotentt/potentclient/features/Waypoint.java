package io.github.dpotentt.potentclient.features;

import java.util.Locale;
import net.minecraft.world.phys.Vec3;

/** A place that the player wants to find again. */
public final class Waypoint {
	public String name = "";
	public static final String SKULL = "\uD83D\uDC80";
	/** One or two letters or emojis that stand for it. Without any, they are the first ones of its name. */
	public String symbol = "";
	public String dimension = "";
	public int x;
	public int y;
	public int z;
	public int color = 0xFFC084FC;
	public boolean shown = true;
	/** Whether this is where the player died last. There is only one of these. */
	public boolean death;

	/** @return the first letters of the first two words of its name */
	public String initials() {
		return initials(this.name);
	}

	public static String initials(String name) {
		StringBuilder letters = new StringBuilder();
		for (String word : name.strip().split("\\s+")) {
			if (!word.isEmpty() && letters.codePointCount(0, letters.length()) < 2) {
				letters.appendCodePoint(word.codePointAt(0));
			}
		}
		return letters.toString().toUpperCase(Locale.ROOT);
	}

	/** @return what is shown on its sign */
	public String letters() {
		// Until 2026-12-24, an X was saved for the place of a death.
		if (this.death && (this.symbol == null || this.symbol.isBlank() || this.symbol.equals("X"))) {
			return SKULL;
		}
		return this.symbol == null || this.symbol.isBlank() ? this.initials() : this.symbol;
	}

	Vec3 middle() {
		return new Vec3(this.x + 0.5, this.y + 1.2, this.z + 0.5);
	}
}
