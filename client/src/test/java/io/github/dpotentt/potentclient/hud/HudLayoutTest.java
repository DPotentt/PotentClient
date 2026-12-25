package io.github.dpotentt.potentclient.hud;

import io.github.dpotentt.potentclient.feature.Option;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.dpotentt.potentclient.settings.SavedFile;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class HudLayoutTest {
	private static final HudFrame FRAME = new HudFrame(null, 0, false);

	@TempDir
	Path folder;

	private Path file() {
		return this.folder.resolve("hud-layout.json");
	}

	/** Like after a start of the game. */
	private HudLayout layout() {
		return new HudLayout(new SavedFile<>(this.file(), HudFile.FORMAT, HudFile.class, HudFile::new));
	}

	private JsonObject elements() throws IOException {
		return JsonParser.parseString(Files.readString(this.file())).getAsJsonObject().getAsJsonObject("elements");
	}

	private static List<String> order(HudLayout layout) {
		return layout.items().stream().map(item -> item.id().getPath()).toList();
	}

	@Test
	void beginsEmptyAndWorksLikeThat() {
		HudLayout layout = this.layout();
		assertTrue(layout.items().isEmpty());
		layout.reset();
		layout.restore(layout.remember());
		layout.save();
		assertTrue(Files.notExists(this.file()));
	}

	@Test
	void doesNotTakeTheSameIdTwice() {
		HudLayout layout = this.layout();
		layout.add(Sample.id("one"), new Sample());
		assertThrows(IllegalArgumentException.class, () -> layout.add(Sample.id("one"), new Sample()));
		assertEquals(List.of("one"), order(layout));
	}

	@Test
	void bringsEverythingBackAfterARestart() {
		HudLayout layout = this.layout();
		Sample element = new Sample();
		HudItem item = layout.add(Sample.id("one"), element);
		layout.add(Sample.id("two"), new Sample());
		Spot place = new Spot(Anchor.BOTTOM, 12.5f, -30, 1.25f, false);
		item.spot(place);
		element.background.set(false);
		element.padding.set(7.5f);
		element.color.set(Sample.Color.PURPLE);
		layout.toTop(item);
		layout.save();

		HudLayout again = this.layout();
		Sample restored = new Sample();
		HudItem one = again.add(Sample.id("one"), restored);
		again.add(Sample.id("two"), new Sample());
		assertEquals(place, one.spot());
		assertFalse(restored.background.get());
		assertEquals(7.5f, restored.padding.get());
		assertEquals(Sample.Color.PURPLE, restored.color.get());
		assertEquals(List.of("two", "one"), order(again));
	}

	@Test
	void writesOnlyWhatThePlayerHasChanged() throws IOException {
		HudLayout layout = this.layout();
		Sample element = new Sample();
		layout.add(Sample.id("one"), element);
		HudItem two = layout.add(Sample.id("two"), new Sample());
		layout.save();
		assertTrue(Files.notExists(this.file()));

		two.spot(two.spot().scaled(2));
		element.padding.set(6f);
		layout.save();
		assertEquals("{\"options\":{\"padding\":6.0}}", this.elements().get("sample:one").toString());
		assertFalse(this.elements().getAsJsonObject("sample:two").has("options"));

		// A later release that begins at a better place: only the one that was never moved goes there.
		HudLayout again = this.layout();
		Sample later = new Sample();
		later.start = Spot.at(Anchor.RIGHT, -4, 0);
		Sample laterTwo = new Sample();
		laterTwo.start = later.start;
		assertEquals(later.start, again.add(Sample.id("one"), later).spot());
		assertEquals(6, later.padding.get());
		assertEquals(Spot.at(Anchor.TOP_LEFT, 4, 4).scaled(2), again.add(Sample.id("two"), laterTwo).spot());
	}

	@Test
	void keepsWhatBelongsToModsThatAreNotThere() throws IOException {
		HudLayout layout = this.layout();
		HudItem gone = layout.add(Sample.id("gone"), new Sample());
		HudItem here = layout.add(Sample.id("here"), new Sample());
		gone.spot(Spot.at(Anchor.CENTER, 1, 2));
		here.spot(Spot.at(Anchor.CENTER, 3, 4));
		layout.save();

		HudLayout without = this.layout();
		without.add(Sample.id("here"), new Sample()).spot(Spot.at(Anchor.CENTER, 5, 6));
		without.save();
		assertTrue(this.elements().has("sample:gone"));

		HudLayout back = this.layout();
		assertEquals(Spot.at(Anchor.CENTER, 1, 2), back.add(Sample.id("gone"), new Sample()).spot());
		assertEquals(Spot.at(Anchor.CENTER, 5, 6), back.add(Sample.id("here"), new Sample()).spot());
	}

	@Test
	void doesNotForgetAChangeWhenAnotherElementComesLater() throws IOException {
		HudLayout layout = this.layout();
		layout.add(Sample.id("one"), new Sample()).spot(Spot.at(Anchor.CENTER, 1, 2));
		layout.add(Sample.id("two"), new Sample());
		layout.save();
		assertTrue(this.elements().getAsJsonObject("sample:one").has("spot"));
	}

	@Test
	void ignoresSingleThingsThatCanNotBeRight() throws IOException {
		Files.writeString(this.file(), """
				{"format": 1, "elements": {
					"sample:one": {
						"spot": {"anchor": "somewhere", "x": 1, "y": 2, "scale": 1, "visible": true},
						"options": {"background": "maybe", "padding": 900, "color": "green", "unknown": 1}
					},
					"sample:two": null,
					"sample:three": {}
				}}""");
		HudLayout layout = this.layout();
		Sample element = new Sample();
		assertEquals(element.start, layout.add(Sample.id("one"), element).spot());
		assertTrue(element.background.get());
		assertEquals(10, element.padding.get());
		assertEquals(Sample.Color.WHITE, element.color.get());
		assertEquals(element.start, layout.add(Sample.id("two"), new Sample()).spot());
		assertEquals(element.start, layout.add(Sample.id("three"), new Sample()).spot());
	}

	@Test
	void startsAfreshWithAFileThatCanNotBeRead() throws IOException {
		Files.writeString(this.file(), "{\"format\": 1, \"elements\": {\"sample:one\": 5}}");
		HudItem item = this.layout().add(Sample.id("one"), new Sample());
		assertEquals(Spot.at(Anchor.TOP_LEFT, 4, 4), item.spot());
		assertTrue(Files.exists(this.folder.resolve("hud-layout.json.unreadable")));
	}

	@Test
	void goesBackToWhatItWasAsked() {
		HudLayout layout = this.layout();
		Sample element = new Sample();
		HudItem one = layout.add(Sample.id("one"), element);
		layout.add(Sample.id("two"), new Sample());
		element.color.set(Sample.Color.PURPLE);
		Map<String, SavedElement> before = layout.remember();
		one.spot(Spot.at(Anchor.CENTER, 0, 0));
		element.color.set(Sample.Color.WHITE);
		element.background.set(false);
		layout.toTop(one);

		layout.restore(before);
		assertEquals(element.start, one.spot());
		assertEquals(Sample.Color.PURPLE, element.color.get());
		assertTrue(element.background.get());
		assertEquals(List.of("one", "two"), order(layout));

		layout.toTop(one);
		layout.reset();
		assertEquals(Sample.Color.WHITE, element.color.get());
		assertEquals(List.of("one", "two"), order(layout));
	}

	@Test
	void anElementThatFailsIsSwitchedOff() {
		HudLayout layout = this.layout();
		Sample broken = new Sample();
		HudItem item = layout.add(Sample.id("one"), broken);
		assertNotNull(item.measure(FRAME, 480, 270));
		broken.mistake = new IllegalStateException("a mistake for the test");
		assertNull(item.measure(FRAME, 480, 270));
		assertTrue(item.hasFailed());
		broken.mistake = null;
		assertNull(item.measure(FRAME, 480, 270));

		Sample outdated = new Sample();
		outdated.outdated = new NoSuchMethodError("made for another version of the game");
		HudItem other = layout.add(Sample.id("two"), outdated);
		assertNull(other.measure(FRAME, 480, 270));
		assertTrue(other.hasFailed());
	}

	@Test
	void doesNotTakeTheSameOptionTwice() {
		HudElement twice = new HudElement() {
			private final Option.Switch option = Option.onOff("same", new Sample().name(), true);

			@Override
			public net.minecraft.network.chat.Component name() {
				return this.option.name();
			}

			@Override
			public Spot start() {
				return Spot.at(Anchor.TOP, 0, 0);
			}

			@Override
			public List<Option<?>> options() {
				return List.of(this.option, this.option);
			}

			@Override
			public HudSize size(HudFrame frame) {
				return HudSize.NOTHING;
			}

			@Override
			public void draw(HudFrame frame) {
			}
		};
		HudLayout layout = this.layout();
		assertThrows(IllegalArgumentException.class, () -> layout.add(Sample.id("twice"), twice));
		assertTrue(layout.items().isEmpty());
	}
}
