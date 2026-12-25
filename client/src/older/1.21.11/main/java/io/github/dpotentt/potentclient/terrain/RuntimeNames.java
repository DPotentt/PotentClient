package io.github.dpotentt.potentclient.terrain;

import java.util.Map;
import net.fabricmc.loader.api.FabricLoader;

/**
 * Until 1.21.11, Mojang shipped the game with unreadable names, and Fabric gives everything a number instead, which mods are
 * translated to. That doesn't reach names that are only written in a text, so those are translated here.
 */
final class RuntimeNames {
	private static final boolean HAS_NUMBERS = FabricLoader.getInstance().getMappingResolver().getCurrentRuntimeNamespace().equals("intermediary");
	private static final Map<String, String> NUMBERS = Map.of(
			"getShadeBrightness", "method_9575",
			"getSeed", "method_9535",
			"skipRendering", "method_9522",
			"prepareChunkRenders", "method_72157");

	private RuntimeNames() {
	}

	static String of(String name) {
		if (!HAS_NUMBERS) {
			return name;
		}
		String number = NUMBERS.get(name);
		if (number == null) {
			throw new IllegalArgumentException("There is no number for " + name);
		}
		return number;
	}

	/** Some mods keep the names of whoever wrote them, and the numbers in another file. Such a name can mean everything. */
	static boolean isUnclear(String name) {
		return HAS_NUMBERS && !name.matches("method_\\d+|<\\w+>");
	}
}
