package io.github.dpotentt.potentclient.gametest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.jspecify.annotations.Nullable;

/** What Fabric calls a part of the game that is hidden, because players' games don't have Mojang's names for them ({@code real+} in tools/play.py). */
final class Numbers {
	/** Loom's list of all names: Mojang's short one, Fabric's and Mojang's readable one. */
	private static final @Nullable String LIST = System.getProperty("potent.names");

	private Numbers() {
	}

	static String of(Class<?> kind, String name) {
		if (LIST == null) {
			return name;
		}
		String wanted = "\t" + kind.getName().replace('.', '/') + "\t";
		boolean inside = false;
		try (var lines = Files.newBufferedReader(Path.of(LIST))) {
			for (String line = lines.readLine(); line != null; line = lines.readLine()) {
				if (line.startsWith("c\t")) {
					inside = line.contains(wanted);
				} else if (inside && (line.startsWith("\tf\t") || line.startsWith("\tm\t")) && line.endsWith("\t" + name)) {
					String[] names = line.split("\t");
					return names[names.length - 2];
				}
			}
		} catch (IOException e) {
			throw new AssertionError(e);
		}
		return name;
	}
}
