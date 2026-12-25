package io.github.dpotentt.potentclient.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.dpotentt.potentclient.PotentClient;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Texts and files for a player without other mods. In the game tests Fabric API is always there, and it hands
 * the mod's files to the game, so they can't notice if the mod doesn't find them itself.
 */
class OwnResourcesTest {
	/** Texts that are asked for by name in the code; the switches have an explanation as well. */
	private static final Pattern TEXT = Pattern.compile("Texts\\.of\\(\"([^\"]+)\"[,)]");
	private static final Pattern SWITCH = Pattern.compile("OwnSwitch\\.of\\(\"([^\"]+)\"");

	@Test
	void textsAreInEnglish() {
		assertEquals("Potent Client", Texts.of("name").getString());
		assertEquals("Up to 75 FPS, VSync on", Texts.of("version.vsync_on", Texts.of("version.limit", 75)).getString());
	}

	@Test
	void unknownTextsDoNoHarm() {
		assertEquals("potent-client.version.of_the_future", Texts.of("version.of_the_future").getString());
		assertEquals("Max FPS", Texts.orElse("preset.max_fps", "max_fps").getString());
		assertEquals("of_the_future", Texts.orElse("preset.of_the_future", "of_the_future").getString());
	}

	@Test
	void theGameGetsTheTextsItDoesNotHave() {
		Map<String, String> game = new HashMap<>(Map.of("potent-client.name", "translated by a resource pack"));
		Texts.addTo(game);
		assertEquals("translated by a resource pack", game.get("potent-client.name"));
		assertEquals("Open Potent Client", game.get("key.potent-client.menu"));
	}

	@Test
	void everyTextInTheCodeExists() throws IOException {
		TreeSet<String> missing = new TreeSet<>();
		int found = 0;
		try (Stream<Path> files = Files.walk(Path.of(System.getProperty("potent.source")))) {
			for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
				String code = Files.readString(file);
				for (Matcher text = TEXT.matcher(code); text.find(); found++) {
					look(text.group(1), missing);
				}
				for (Matcher own = SWITCH.matcher(code); own.find(); found++) {
					look(own.group(1), missing);
					look(own.group(1) + ".hint", missing);
				}
			}
		}
		assertTrue(found > 30, "the search finds texts: " + found);
		assertEquals(new TreeSet<>(), missing);
	}

	private static void look(String key, TreeSet<String> missing) {
		if (Texts.of(key).getString().equals("potent-client." + key)) {
			missing.add(key);
		}
	}

	@Test
	void filesComeFromTheJar() throws IOException {
		for (String path : List.of("font/manrope-medium.ttf", "font/manrope-extrabold.ttf", "font/manrope-licence.txt", "icon.png")) {
			try (InputStream file = PotentClient.resource(path)) {
				assertTrue(file.readAllBytes().length > 1000, path);
			}
		}
		assertThrows(FileNotFoundException.class, () -> PotentClient.resource("font/missing.ttf"));
	}
}
