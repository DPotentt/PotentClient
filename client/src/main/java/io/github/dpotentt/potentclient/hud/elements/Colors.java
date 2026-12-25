package io.github.dpotentt.potentclient.hud.elements;

import io.github.dpotentt.potentclient.ui.draw.Palette;

/** Colours that say how good a value is. */
final class Colors {
	static final int GOOD = 0xFF4ADE80;
	static final int FAIR = 0xFFFACC15;
	static final int BAD = 0xFFF87171;

	private Colors() {
	}

	/** @param part from 0 for bad to 1 for good */
	static int of(float part) {
		return part >= 0.5f ? Palette.mix(FAIR, GOOD, Math.min(1, part * 2 - 1)) : Palette.mix(BAD, FAIR, Math.max(0, part * 2));
	}
}
