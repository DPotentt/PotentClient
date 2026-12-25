package io.github.dpotentt.potentclient.settings;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SavedFileTest {
	@TempDir
	Path folder;

	private Path path() {
		return this.folder.resolve("not/there/yet/settings.json");
	}

	private SavedFile<ClientSettings> file() {
		return new SavedFile<>(this.path(), ClientSettings.FORMAT, ClientSettings.class, ClientSettings::new);
	}

	private List<String> names() throws IOException {
		try (Stream<Path> files = Files.list(this.path().getParent())) {
			return files.map(file -> file.getFileName().toString()).sorted().toList();
		}
	}

	@Test
	void startsFreshWithoutAFile() {
		ClientSettings settings = this.file().read();
		assertTrue(settings.mainMenu && settings.settingsMenu);
		assertTrue(settings.animations && settings.behindMenus == ClientSettings.Behind.VIDEO && settings.hud);
		assertFalse(Files.exists(this.path()));
	}

	@Test
	void remembersWhatWasSaved() throws IOException {
		ClientSettings settings = new ClientSettings();
		settings.animations = false;
		settings.behindMenus = ClientSettings.Behind.PLAIN;
		assertTrue(this.file().write(settings));
		ClientSettings again = this.file().read();
		assertFalse(again.animations || again.behindMenus != ClientSettings.Behind.PLAIN);
		assertTrue(again.mainMenu && again.settingsMenu);
		assertEquals(List.of("settings.json"), this.names());
		assertTrue(Files.readString(this.path()).contains("\"format\": 1"));
	}

	@Test
	void settingsOfLaterReleasesHaveTheirFirstValue() throws IOException {
		Files.createDirectories(this.path().getParent());
		Files.writeString(this.path(), "{\"format\": 1, \"animations\": false, \"of_the_future\": 3}");
		ClientSettings settings = this.file().read();
		assertFalse(settings.animations);
		assertTrue(settings.hud);
	}

	@Test
	void keepsAFileThatItCannotRead() throws IOException {
		for (String text : List.of("", "[]", "{", "{\"format\": 99}", "{\"animations\": false}", "{\"format\": 1, \"hud\": [1]}")) {
			Files.createDirectories(this.path().getParent());
			Files.writeString(this.path(), text);
			assertTrue(this.file().read().animations, "starts fresh after: " + text);
			assertEquals(text, Files.readString(this.path().resolveSibling("settings.json.unreadable")));
		}
	}

	@Test
	void saysSoIfItCannotSave() throws IOException {
		Files.writeString(this.folder.resolve("not"), "a file where the folder should be");
		assertFalse(this.file().write(new ClientSettings()));
	}
}
