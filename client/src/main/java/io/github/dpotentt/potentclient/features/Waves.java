package io.github.dpotentt.potentclient.features;

import net.minecraft.util.Util;

/** Things that come and go all the time. */
final class Waves {
	private Waves() {
	}

	/** @return from 0 to 1 and back again in this many milliseconds */
	static float at(float duration) {
		return 0.5f - 0.5f * (float) Math.cos(Util.getMillis() % (long) duration / duration * 2 * Math.PI);
	}
}
