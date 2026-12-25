package io.github.dpotentt.potentclient.link;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import io.github.dpotentt.potentclient.link.LauncherLink.State;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LinkTest {
	/** Exactly what the launcher writes; launcher/core checks its side against the same file. */
	private static final Path SAMPLE = Path.of("src/test/resources/launch.json");

	@TempDir
	Path folder;

	private Path sample() throws IOException {
		return Files.copy(SAMPLE, this.folder.resolve("launch.json"));
	}

	private void replace(Path file, String from, String to) throws IOException {
		String text = Files.readString(file);
		assertTrue(text.contains(from), "the sample contains " + from);
		FileTime before = Files.getLastModifiedTime(file);
		Files.writeString(file, text.replace(from, to));
		// File systems with coarse dates would hide a change this soon after the last one.
		Files.setLastModifiedTime(file, FileTime.fromMillis(before.toMillis() + 2000));
	}

	@Test
	void readsWhatTheLauncherWrites() throws Exception {
		LaunchFile file = LaunchFile.parse(Files.readString(SAMPLE));
		assertEquals("0.1.0", file.launcherVersion());
		assertEquals("0.1.0+26.4.1", file.modVersion());
		assertEquals(new LauncherSettings("custom", 144, true, false, "vulkan", 4096), file.settings());
		assertEquals(new AccountLine.Address(40123, "0f1e2d3c"), file.accounts());
		assertFalse(file.toString().contains("0f1e2d3c"), "the password is never printed");
	}

	/** Each start of the launcher has another port and another password. */
	@Test
	void findsALauncherThatWasOpenedAgain() throws Exception {
		Path file = this.sample();
		LauncherLink link = LauncherLink.open(file.toString(), "0.1.0+26.4.1");
		assertNotNull(link.accounts());
		this.replace(file, "\"port\": 40123", "\"port\": 40124");
		link.check((before, after) -> {
			throw new AssertionError("no setting has changed");
		});
		assertEquals(40124, link.latest().accounts().port());
	}

	/** Also from a launcher that knows nothing about this yet. */
	@Test
	void withoutTheAccountsEverythingElseWorks() throws Exception {
		Path file = this.sample();
		String text = Files.readString(file);
		Files.writeString(file, text.replaceFirst(",\\s*\"accounts\": \\{[^}]*}", ""));
		LauncherLink link = LauncherLink.open(file.toString(), "0.1.0+26.4.1");
		assertEquals(State.MATCHED, link.state());
		assertNull(link.accounts());
		assertNull(LauncherLink.open(null, "0.1.0+26.4.1").accounts());
	}

	@Test
	void anotherFormatIsNotMistakenForADamagedFile() throws Exception {
		Path file = this.sample();
		this.replace(file, "\"format\": 1", "\"format\": 2");
		assertThrows(LaunchFile.OtherFormatException.class, () -> LaunchFile.parse(Files.readString(file)));
	}

	@Test
	void damagedFilesAreRefused() throws Exception {
		String text = Files.readString(SAMPLE);
		List<String> damaged = List.of(
				"",
				"[]",
				"null",
				"{}",
				"{\"format\": \"one\"}",
				"{\"format\": 1}",
				text.substring(0, text.length() / 2),
				text.replace("\"launcher_version\"", "\"other\""),
				text.replace("\"mod_version\"", "\"other\""),
				text.replace("\"preset\"", "\"other\""),
				text.replace("\"graphics\"", "\"other\""),
				text.replace("\"password\"", "\"other\""),
				text.replace("144", "\"many\""));
		for (String each : damaged) {
			assertThrows(JsonParseException.class, () -> LaunchFile.parse(each), each);
		}
	}

	@Test
	void knowsWhetherTheVersionsBelongTogether() throws Exception {
		String file = this.sample().toString();
		assertEquals(State.MATCHED, LauncherLink.open(file, "0.1.0+26.4.1").state());
		assertEquals(State.OTHER_VERSION, LauncherLink.open(file, "0.2.0+26.4.1").state());
	}

	@Test
	void aGameStartedWithoutTheLauncherWorksAlone() {
		LauncherLink link = LauncherLink.open(null, "0.1.0+26.4.1");
		assertEquals(State.ALONE, link.state());
		assertNull(link.atStart());
		link.answer(1, "Vulkan", "GPU", null);
	}

	@Test
	void aMissingOrDamagedFileDoesNotStopTheGame() throws Exception {
		assertEquals(State.UNREADABLE, LauncherLink.open(this.folder.resolve("none.json").toString(), "1").state());
		Path file = this.sample();
		this.replace(file, "\"format\"", "\"shape\"");
		LauncherLink link = LauncherLink.open(file.toString(), "1");
		assertEquals(State.UNREADABLE, link.state());

		// The launcher still hears which mod is running, so it can say that the two don't fit.
		link.answer(1, "Vulkan", "GPU", null);
		assertTrue(Files.exists(this.folder.resolve("answer.json")));
	}

	@Test
	void theAnswerIsWhatTheLauncherExpects() throws Exception {
		LauncherLink link = LauncherLink.open(this.sample().toString(), "0.1.0+26.4.1");
		link.answer(8250, "Vulkan", "Some \"GPU\"", null);
		assertEquals(json(Path.of("src/test/resources/answer.json")), json(this.folder.resolve("answer.json")));
		link.answer(8250, "Vulkan", "Some \"GPU\"", "There is no graphics card with Vulkan");
		assertEquals(json(Path.of("src/test/resources/answer-fallback.json")), json(this.folder.resolve("answer.json")));
		try (var files = Files.list(this.folder)) {
			assertEquals(2, files.count(), "no unfinished file is left behind");
		}
	}

	private static JsonElement json(Path file) throws IOException {
		return JsonParser.parseString(Files.readString(file));
	}

	@Test
	void noticesNewSettings() throws Exception {
		Path file = this.sample();
		LauncherLink link = LauncherLink.open(file.toString(), "0.1.0+26.4.1");
		List<LauncherSettings> seen = new ArrayList<>();
		link.check((before, after) -> seen.addAll(List.of(before, after)));
		assertTrue(seen.isEmpty(), "nothing has changed yet");

		this.replace(file, "144", "60");
		link.check((before, after) -> seen.addAll(List.of(before, after)));
		link.check((before, after) -> seen.addAll(List.of(before, after)));
		assertEquals(List.of(144, 60), seen.stream().map(LauncherSettings::fpsLimit).toList());
		assertNotNull(link.atStart());
		assertNotNull(link.latest());
		assertEquals(144, link.atStart().settings().fpsLimit());
		assertEquals(60, link.latest().settings().fpsLimit());
	}

	@Test
	void keepsTheLastGoodSettings() throws Exception {
		Path file = this.sample();
		LauncherLink link = LauncherLink.open(file.toString(), "0.1.0+26.4.1");
		this.replace(file, "144", "oops");
		link.check((before, after) -> {
			throw new AssertionError("a damaged file is not a change");
		});
		assertEquals(link.atStart(), link.latest());

		Files.delete(file);
		link.check((before, after) -> {
			throw new AssertionError("a missing file is not a change");
		});

		// The same settings written again are no change either.
		Files.copy(SAMPLE, file);
		link.check((before, after) -> {
			throw new AssertionError("the settings are the same");
		});
		assertFalse(link.latest() == null);
	}
}
