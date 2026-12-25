package io.github.dpotentt.potentclient.terrain;

/** Unit tests run without Fabric Loader, which knows whether names are translated. Here, they never are. {@code real+} in tools/play.py tries out the real one. */
final class RuntimeNames {
	private RuntimeNames() {
	}

	static String of(String name) {
		return name;
	}

	static boolean isUnclear(String name) {
		return false;
	}
}
