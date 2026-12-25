package io.github.dpotentt.potentclient.link;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParseException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BottlesTest {
	private static final UUID ALEX = UUID.fromString("11111111-1111-4111-8111-111111111111");
	private static final UUID SAM = UUID.fromString("22222222-2222-4222-8222-222222222222");

	@TempDir
	Path folder;

	private static String file(boolean everybody, String colour) {
		return "{\"format\":1,\"everybody\":" + everybody + ",\"members\":{\"11111111111141118111111111111111\":\"" + colour + "\"}}";
	}

	@Test
	void everybodyHasTheRightOne() {
		Bottles some = Bottles.parse(file(false, "green"));
		assertEquals(3, some.of(ALEX));
		assertEquals(0, some.of(SAM));
		Bottles all = Bottles.parse(file(true, "diamond"));
		assertEquals(8, all.of(ALEX));
		assertEquals(1, all.of(SAM));
		assertEquals(1, Bottles.parse(file(false, "a new one")).of(ALEX));
		assertEquals(0, Bottles.EMPTY.of(ALEX));
	}

	@Test
	void nonsenseIsRefused() {
		for (String text : new String[] {"", "[]", "{}", "{\"format\":2}", "{\"format\":1,\"everybody\":true}"}) {
			assertThrows(JsonParseException.class, () -> Bottles.parse(text), text);
		}
	}

	@Test
	void thePicturesAreInTheSameOrder() throws IOException {
		String font = Files.readString(Path.of("src/main/resources/assets/potent-client/font/icons.json"));
		int last = 0;
		for (String colour : Bottles.COLOURS) {
			int place = font.indexOf("flask_" + colour + ".png");
			assertTrue(place > last, colour);
			last = place;
		}
	}

	@Test
	void changesAreSeenWhileTheGameRuns() throws IOException {
		Path launch = Files.copy(Path.of("src/test/resources/launch.json"), this.folder.resolve("launch.json"));
		LauncherLink link = LauncherLink.open(launch.toString(), "0.1.0+26.4.1");
		assertEquals(0, link.bottles().of(ALEX));
		Path plus = Files.writeString(this.folder.resolve("plus.json"), file(false, "blue"));
		link.checkBottles();
		assertEquals(2, link.bottles().of(ALEX));
		Files.writeString(plus, "broken");
		Files.setLastModifiedTime(plus, java.nio.file.attribute.FileTime.fromMillis(0));
		link.checkBottles();
		assertEquals(2, link.bottles().of(ALEX), "what was there before stays");
	}
}
