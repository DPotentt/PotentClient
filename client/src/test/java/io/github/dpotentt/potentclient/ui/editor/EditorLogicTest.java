package io.github.dpotentt.potentclient.ui.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.dpotentt.potentclient.hud.Anchor;
import io.github.dpotentt.potentclient.hud.HudBox;
import io.github.dpotentt.potentclient.hud.HudFile;
import io.github.dpotentt.potentclient.hud.HudItem;
import io.github.dpotentt.potentclient.hud.HudLayout;
import io.github.dpotentt.potentclient.hud.Sample;
import io.github.dpotentt.potentclient.hud.Spot;
import io.github.dpotentt.potentclient.settings.SavedFile;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EditorLogicTest {
	@TempDir
	Path folder;

	private static float snap(float start, Snapping.Span... others) {
		return Snapping.find(start, 50, 480, 3, List.of(others)).start();
	}

	@Test
	void linesUpWithTheScreen() {
		assertEquals(4, snap(5.5f));
		assertEquals(0, snap(1));
		assertEquals(215, snap(217));
		assertEquals(426, snap(424));
		assertEquals(430, snap(429));
	}

	@Test
	void staysWhereNothingIsClose() {
		Snapping.Place place = Snapping.find(100, 50, 480, 3, List.of(new Snapping.Span(300, 340)));
		assertEquals(100, place.start());
		assertTrue(Float.isNaN(place.line()));
	}

	@Test
	void linesUpWithOtherElements() {
		Snapping.Span other = new Snapping.Span(100, 180);
		assertEquals(100, snap(98, other));
		assertEquals(130, snap(131, other));
		assertEquals(115, snap(116.5f, other));
		// Next to it, with a small gap.
		assertEquals(182, snap(184, other));
		assertEquals(48, snap(47, other));
	}

	@Test
	void theLineIsWhereThingsMeet() {
		assertEquals(240, Snapping.find(214, 50, 480, 3, List.of()).line());
		assertEquals(476, Snapping.find(425, 50, 480, 3, List.of()).line());
		assertEquals(180, Snapping.find(131, 50, 480, 3, List.of(new Snapping.Span(100, 180))).line());
	}

	@Test
	void theCardStaysInTheMiddleWhileItCan() {
		HudBox middle = new HudBox(124, 87, 232, 96);
		assertEquals(middle, Room.find(Room.MIDDLE, 232, 96, 480, 270, List.of(), null));
		assertEquals(middle, Room.find(Room.MIDDLE, 232, 96, 480, 270, List.of(new HudBox(4, 4, 80, 20), new HudBox(400, 120, 76, 20)), null));
	}

	@Test
	void theCardMakesRoomForAnElement() {
		HudBox element = new HudBox(200, 125, 80, 20);
		HudBox card = Room.find(Room.MIDDLE, 232, 96, 480, 270, List.of(element), null);
		assertEquals(0, Room.hidden(element, card));
		assertEquals(124, card.left());
		assertEquals(8, card.top());
		HudBox above = new HudBox(200, 20, 80, 20);
		assertEquals(166, Room.find(Room.MIDDLE, 232, 96, 480, 270, List.of(element, above), null).top());
	}

	@Test
	void theSmallButtonsGoToAFreeCorner() {
		HudBox block = Room.find(Room.MIDDLE, 232, 96, 480, 270, List.of(), null);
		assertEquals(new HudBox(8, 240, 100, 22), Room.find(Room.CORNER, 100, 22, 480, 270, List.of(), block));
		HudBox element = new HudBox(4, 236, 80, 30);
		assertEquals(new HudBox(372, 240, 100, 22), Room.find(Room.CORNER, 100, 22, 480, 270, List.of(element), block));
	}

	@Test
	void theSmallButtonsAreNeverOnTheLargeOnes() {
		// The large ones had to go down, because there is an element in the middle.
		HudBox block = new HudBox(8, 166, 232, 96);
		HudBox tools = Room.find(Room.CORNER, 100, 22, 480, 270, List.of(new HudBox(380, 230, 90, 30)), block);
		assertEquals(0, Room.hidden(block, tools));
		assertEquals(8, tools.top());
	}

	@Test
	void theCardIsNeverOutside() {
		HudBox everywhere = new HudBox(0, 0, 320, 240);
		HudBox card = Room.find(Room.MIDDLE, 232, 96, 320, 240, List.of(everywhere, new HudBox(100, 100, 100, 40)), null);
		assertTrue(card.left() >= 0 && card.right() <= 320 && card.top() >= 0 && card.bottom() <= 240);
	}

	@Test
	void takesStepsBackAndForth() throws InterruptedException {
		HudLayout layout = new HudLayout(new SavedFile<>(this.folder.resolve("layout.json"), HudFile.FORMAT, HudFile.class, HudFile::new));
		HudItem item = layout.add(Sample.id("one"), new Sample());
		History history = new History(layout);
		Spot start = item.spot();
		assertFalse(history.canUndo() || history.canRedo());

		// Two small steps right after each other are one, but something else isn't part of it.
		history.remember("nudge");
		item.spot(Spot.at(Anchor.TOP_LEFT, 5, 4));
		history.remember("nudge");
		Spot nudged = Spot.at(Anchor.TOP_LEFT, 6, 4);
		item.spot(nudged);
		history.remember("scale");
		Spot scaled = nudged.scaled(2);
		item.spot(scaled);

		history.undo();
		assertEquals(nudged, item.spot());
		history.undo();
		assertEquals(start, item.spot());
		assertFalse(history.canUndo());
		history.undo();
		assertEquals(start, item.spot());
		history.redo();
		history.redo();
		assertEquals(scaled, item.spot());
		assertFalse(history.canRedo());

		// A new step after going back: what came later is gone.
		history.undo();
		history.remember("scale");
		item.spot(nudged.scaled(3));
		assertFalse(history.canRedo());
		history.undo();
		assertEquals(nudged, item.spot());
	}

	@Test
	void doesNotRememberForever() {
		HudLayout layout = new HudLayout(new SavedFile<>(this.folder.resolve("layout.json"), HudFile.FORMAT, HudFile.class, HudFile::new));
		HudItem item = layout.add(Sample.id("one"), new Sample());
		History history = new History(layout);
		for (int i = 0; i < 150; i++) {
			history.remember("step " + i);
			item.spot(Spot.at(Anchor.TOP_LEFT, i, 0));
		}
		int steps = 0;
		while (history.canUndo()) {
			history.undo();
			steps++;
		}
		assertEquals(100, steps);
		assertEquals(49, item.spot().x());
	}
}
