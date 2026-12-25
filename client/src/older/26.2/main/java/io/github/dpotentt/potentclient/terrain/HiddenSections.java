package io.github.dpotentt.potentclient.terrain;

/**
 * In newer versions, our renderer leaves out what is hidden behind other sections. That needs lists of draws that the graphics card reads
 * by itself, and the game doesn't have them here yet, so everything is drawn.
 */
public final class HiddenSections {
	private HiddenSections() {
	}

	public static boolean areLeftOut() {
		return false;
	}

	/** There will be new lists. */
	public static void begin() {
	}

	/** A layer of a section is in the list now. */
	public static void add(int room) {
	}
}
