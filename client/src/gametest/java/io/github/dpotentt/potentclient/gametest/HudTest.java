package io.github.dpotentt.potentclient.gametest;

import static io.github.dpotentt.potentclient.gametest.Steps.check;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.dpotentt.potentclient.PotentClient;
import io.github.dpotentt.potentclient.hud.Anchor;
import io.github.dpotentt.potentclient.hud.HudBox;
import io.github.dpotentt.potentclient.hud.HudItem;
import io.github.dpotentt.potentclient.hud.PotentHud;
import io.github.dpotentt.potentclient.hud.SavedElement;
import io.github.dpotentt.potentclient.hud.Spot;
import io.github.dpotentt.potentclient.ui.editor.HudEditor;
import io.github.dpotentt.potentclient.ui.hub.Hub;
import io.github.dpotentt.potentclient.ui.menu.MainMenu;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.input.InputQuirks;

/** The HUD: with what Potent Client brings, with nothing, and with elements that only exist here. */
public final class HudTest extends GameTest {
	private static final int LEFT = InputConstants.MOUSE_BUTTON_LEFT;
	private static final int RIGHT = InputConstants.MOUSE_BUTTON_RIGHT;
	private static final int CTRL = InputQuirks.EDIT_SHORTCUT_KEY_MODIFIER;
	private static final int SHIFT = 1;
	private static final int[] SIZE = {1280, 720, 3};
	private static final String FIRST = "Test element";
	private static final String SECOND = "Second element";

	private final TestElement first = TestElement.first();
	private final TestElement second = TestElement.second();

	@Override
	protected void run() {
		this.steps.size(SIZE);
		check(this.context.computeOnClient(game -> PotentHud.layout().items().size() > 20), "Potent Client brings elements");
		this.context.runOnClient(game -> TestElement.removeOthers());
		this.editorWithoutElements();
		this.registers();
		this.moves();
		this.linesUp();
		this.resizes();
		this.usesTheKeyboard();
		this.undoes();
		this.showsOptions();
		this.listsElements();
		this.hasCards();
		this.keepsItsPlaceInOtherWindows();
		this.enterWorld();
		this.leadsToTheWindow();
		this.isShownInTheWorld();
		this.opensWithItsKey();
		this.survivesAMistake();
		this.context.runOnClient(game -> {
			PotentHud.layout().reset();
			PotentHud.layout().save();
		});
		this.leaveWorld();
	}

	/** In a world the key opens it at once, and in the main menu there is a button for it in the window. */
	private void openEditor() {
		this.steps.key(InputConstants.KEY_RSHIFT);
		this.context.waitTick();
		if (this.isOpen(Hub.class)) {
			this.steps.click("potent-client.hud.edit");
		}
		this.context.waitForScreen(HudEditor.class);
		this.context.waitTicks(2);
	}

	/** Leaves the editor, and the window behind it if there is one. */
	private void closeEditor() {
		this.steps.click("gui.done");
		this.context.waitTick();
		check(!this.isOpen(HudEditor.class), "the editor is closed");
		if (this.isOpen(Hub.class)) {
			this.done();
		}
	}

	private boolean isActive(String key) {
		return this.context.computeOnClient(game -> Steps.find(game, key).isActive());
	}

	private String narration() {
		return this.context.computeOnClient(Steps::narration);
	}

	private void editorWithoutElements() {
		this.openPage("potent-client.page.hud");
		check(this.steps.hasRow("There are no HUD elements in this version yet."), "the page says that there are none");
		this.done();

		this.openEditor();
		check(this.narration().contains("There is nothing to arrange yet"), "the editor says that it is empty: " + this.narration());
		for (String key : List.of("elements", "undo", "redo", "snap", "reset_all")) {
			check(!this.steps.has("potent-client.hud." + key), "there is no button that has nothing to do: " + key);
		}
		// Nothing that could be dragged, and nothing happens.
		this.steps.drag(30, 30, 80, 60);
		this.steps.drop();
		this.steps.press(InputConstants.KEY_Z, CTRL);
		this.steps.key(InputConstants.KEY_DELETE);
		check(this.isOpen(HudEditor.class), "the editor is still open");
		this.steps.escapeTo(Hub.class);
		this.steps.escapeTo(MainMenu.class);
	}

	/** The large buttons in the middle, in a world. */
	private void leadsToTheWindow() {
		this.openEditor();
		for (String[] way : new String[][] {{"potent-client.page.mods", "Mods"}, {"options.title", "Options"}, {"potent-client.page.hud", "HUD"}}) {
			this.steps.click(way[0]);
			this.context.waitForScreen(Hub.class);
			check(this.narration().contains(way[1]), "the button leads to " + way[1] + ", not to " + this.narration());
			this.context.waitTick();
			this.steps.click("potent-client.hud.edit");
			this.context.waitForScreen(HudEditor.class);
			this.context.waitTicks(2);
		}
		this.steps.click("potent-client.page.mods");
		this.context.waitForScreen(Hub.class);
		this.steps.escapeTo(HudEditor.class);
		this.steps.key(InputConstants.KEY_RSHIFT);
		check(this.isPlaying(), "the key that has opened it closes it");

		this.openEditor();
		this.steps.click("potent-client.page.mods");
		this.context.waitForScreen(Hub.class);
		this.steps.key(InputConstants.KEY_RSHIFT);
		check(this.isPlaying(), "and it also closes both at once");
	}

	private boolean isPlaying() {
		return this.context.computeOnClient(game -> game.gui.screen() == null);
	}

	private void registers() {
		this.context.runOnClient(game -> {
			PotentHud.register(TestElement.id("first"), this.first);
			PotentHud.register(TestElement.id("second"), this.second);
			try {
				PotentHud.register(TestElement.id("first"), TestElement.second());
			} catch (IllegalArgumentException e) {
				check(PotentHud.layout().items().size() == 2, "the element with the same id isn't there");
				return;
			}
			throw new AssertionError("a second element with the same id is refused");
		});
	}

	private HudItem item(TestElement element) {
		return PotentHud.layout().find(TestElement.id(element == this.first ? "first" : "second"));
	}

	private Spot spot(TestElement element) {
		return this.context.computeOnClient(game -> this.item(element).spot());
	}

	/** Where the element is in GUI pixels. */
	private HudBox box(TestElement element) {
		return this.context.computeOnClient(game -> this.item(element).spot().box(element.size(),
				game.getWindow().getGuiScaledWidth(), game.getWindow().getGuiScaledHeight()));
	}

	private double[] screen() {
		return this.context.computeOnClient(game -> new double[] {game.getWindow().getGuiScaledWidth(), game.getWindow().getGuiScaledHeight()});
	}

	private static void near(double is, double wanted, String what) {
		check(Math.abs(is - wanted) < 0.35, what + ", but it is " + is + " instead of " + wanted);
	}

	/** Drags the first element. */
	private void dragBy(double x, double y) {
		double[] from = this.steps.pointAt(FIRST);
		this.steps.drag(from[0], from[1], from[0] + x, from[1] + y);
		this.steps.drop();
		this.context.waitTicks(2);
	}

	private void moves() {
		this.openEditor();
		HudBox before = this.box(this.first);
		near(before.left(), 4, "it begins where it wants to be");
		this.dragBy(61, 47);
		HudBox after = this.box(this.first);
		near(after.left(), before.left() + 61, "it moves as far to the right as the mouse");
		near(after.top(), before.top() + 47, "it moves as far down as the mouse");
		check(this.spot(this.first).anchor() == Anchor.TOP_LEFT, "it still belongs to the corner");
		check(this.spot(this.second).equals(this.second.start()), "the other element stays");
		// Never out of the window.
		this.dragBy(-300, -200);
		near(this.box(this.first).left(), 0, "it stops at the left edge");
		near(this.box(this.first).top(), 0, "it stops at the upper edge");
	}

	private void linesUp() {
		double[] screen = this.screen();
		HudBox box = this.box(this.first);
		double toMiddleX = (screen[0] - box.width()) / 2 - box.left();
		double toMiddleY = (screen[1] - box.height()) / 2 - box.top();
		this.dragBy(toMiddleX + 2, toMiddleY - 2);
		check(this.spot(this.first).equals(new Spot(Anchor.CENTER, 0, 0, 1, true)), "it jumps into the exact middle: " + this.spot(this.first));

		// The same way back and there again, but with Ctrl.
		this.dragBy(-toMiddleX, -toMiddleY);
		HudBox start = this.box(this.first);
		double[] from = this.steps.pointAt(FIRST);
		this.steps.drag(from[0], from[1], from[0] + 20, from[1] + 20);
		this.context.getInput().holdControl();
		this.steps.pointAt(from[0] + toMiddleX - start.left() + 2, from[1] + toMiddleY - start.top() - 2);
		this.steps.drop();
		this.context.getInput().releaseControl();
		check(this.spot(this.first).x() != 0 && this.spot(this.first).y() != 0, "with Ctrl it stays where it was dropped: " + this.spot(this.first));
		this.steps.click("potent-client.hud.snap");
		check(!PotentClient.settings().hudSnapping, "lining up can be switched off");
		this.steps.click("potent-client.hud.snap");
		check(PotentClient.settings().hudSnapping, "and on again");

		// Next to the other element.
		this.context.runOnClient(game -> this.item(this.first).reset());
		this.context.waitTicks(2);
		HudBox other = this.box(this.second);
		HudBox own = this.box(this.first);
		this.dragBy(other.left() - own.left() + 1.5, other.bottom() - own.top() + 1);
		near(this.box(this.first).left(), other.left(), "it has the same left edge as the other one");
		near(this.box(this.first).top(), other.bottom() + 2, "it is right below the other one");
		this.closeEditor();
	}

	private void resizes() {
		this.context.runOnClient(game -> PotentHud.layout().reset());
		this.openEditor();
		this.dragBy(61, 47);
		HudBox before = this.box(this.first);
		this.steps.drag(before.right(), before.bottom(), before.right() + before.width() / 2, before.bottom() + before.height() / 2);
		this.steps.drop();
		this.context.waitTicks(2);
		near(this.spot(this.first).scale(), 1.5, "a corner makes it larger");
		near(this.box(this.first).left(), before.left(), "the other corner stays where it was");
		near(this.box(this.first).top(), before.top(), "the other corner stays where it was");

		HudBox large = this.box(this.first);
		this.steps.drag(large.left(), large.top(), large.left() + 400, large.top() + 200);
		this.steps.drop();
		this.context.waitTicks(2);
		near(this.spot(this.first).scale(), Spot.SMALLEST, "it doesn't get smaller than that");
		near(this.box(this.first).right(), large.right(), "now the lower right corner has stayed");

		this.steps.pointAt(FIRST);
		this.context.getInput().scroll(1);
		this.context.waitTick();
		check(Math.abs(this.spot(this.first).scale() - 0.55) < 0.001, "the wheel makes it larger by 5 %: " + this.spot(this.first).scale());
		this.context.getInput().scroll(-1);
		this.context.waitTick();
		check(Math.abs(this.spot(this.first).scale() - 0.5) < 0.001, "and smaller again: " + this.spot(this.first).scale());
		this.steps.click("potent-client.hud.reset_all");
		check(this.spot(this.first).equals(this.first.start()), "everything is as in the beginning");
		this.closeEditor();
	}

	private void usesTheKeyboard() {
		this.openEditor();
		this.steps.tabTo(FIRST);
		for (int i = 0; i < 3; i++) {
			this.steps.key(InputConstants.KEY_RIGHT);
		}
		this.steps.press(InputConstants.KEY_DOWN, SHIFT);
		near(this.box(this.first).left(), 7, "the arrow keys move it by one");
		near(this.box(this.first).top(), 14, "with Shift they move it by ten");
		this.steps.key(InputConstants.KEY_EQUALS);
		this.steps.key(InputConstants.KEY_EQUALS);
		check(Math.abs(this.spot(this.first).scale() - 1.1) < 0.001, "the plus key makes it larger: " + this.spot(this.first).scale());
		this.steps.key(InputConstants.KEY_MINUS);
		check(Math.abs(this.spot(this.first).scale() - 1.05) < 0.001, "the minus key makes it smaller: " + this.spot(this.first).scale());

		this.steps.key(InputConstants.KEY_DELETE);
		check(!this.spot(this.first).visible(), "the Delete key hides it");
		this.steps.tabTo(SECOND);
		this.steps.key(InputConstants.KEY_DELETE);
		check(this.narration().contains("All elements are hidden."), "the editor says how they come back: " + this.narration());
		this.steps.press(InputConstants.KEY_Z, CTRL);
		this.steps.press(InputConstants.KEY_Z, CTRL);
		check(this.spot(this.first).visible() && this.spot(this.second).visible(), "both are back");

		this.steps.tabTo(FIRST);
		this.steps.key(InputConstants.KEY_RETURN);
		check(this.narration().contains(FIRST), "Enter opens its options: " + this.narration());
		this.steps.key(InputConstants.KEY_ESCAPE);
		check(this.isOpen(HudEditor.class) && !this.narration().contains(FIRST), "Escape first closes the options");
		this.steps.click("potent-client.hud.reset_all");
		this.closeEditor();
	}

	private Map<String, SavedElement> remember() {
		return this.context.computeOnClient(game -> PotentHud.layout().remember());
	}

	private void undoes() {
		this.openEditor();
		check(!this.isActive("potent-client.hud.undo") && !this.isActive("potent-client.hud.redo"), "a fresh editor has nothing to undo");
		Map<String, SavedElement> start = this.remember();
		this.dragBy(61, 47);
		Map<String, SavedElement> moved = this.remember();
		this.steps.pointAt(FIRST);
		this.context.getInput().scroll(1);
		this.context.waitTick();
		this.context.getInput().scroll(1);
		this.context.waitTick();
		Map<String, SavedElement> resized = this.remember();
		check(!start.equals(moved) && !moved.equals(resized), "there is something to undo");

		this.steps.click("potent-client.hud.undo");
		check(this.remember().equals(moved), "turning the wheel is undone all at once");
		this.steps.press(InputConstants.KEY_Z, CTRL);
		check(this.remember().equals(start), "then the move is undone");
		check(!this.isActive("potent-client.hud.undo"), "then there is nothing left");
		this.steps.press(InputConstants.KEY_Y, CTRL);
		check(this.remember().equals(moved), "Ctrl and Y do it again");
		this.steps.press(InputConstants.KEY_Z, CTRL | SHIFT);
		check(this.remember().equals(resized), "Ctrl, Shift and Z as well");
		this.steps.click("potent-client.hud.reset_all");
		check(this.remember().equals(start), "everything is as in the beginning");
		this.steps.press(InputConstants.KEY_Z, CTRL);
		check(this.remember().equals(resized), "even that can be undone");
		this.steps.click("potent-client.hud.reset_all");
		this.closeEditor();
	}

	private void showsOptions() {
		this.openEditor();
		this.steps.click(FIRST, RIGHT);
		this.context.waitTicks(2);
		for (String row : List.of("Only there to try out the editor.", "Shown", "Size", "Background", "Padding", "Icon", "Reset")) {
			check(this.steps.hasRow(row), "the options have a line " + row);
		}
		this.steps.clickRow("Background");
		check(!this.first.background.get(), "the switch turns it off");
		this.steps.slide("Padding", 1);
		check(this.first.padding.get() == 12, "the slider goes to its end: " + this.first.padding.get());
		this.steps.clickRow("Icon");
		check(this.first.side.get() == TestElement.Side.RIGHT, "the choice goes on");
		this.steps.slide("Size", 1);
		near(this.spot(this.first).scale(), Spot.LARGEST, "the slider changes the size");
		this.steps.slide("Size", 0.2);
		near(this.spot(this.first).scale(), 1, "the slider changes the size");
		this.steps.clickRow("Shown");
		check(!this.spot(this.first).visible(), "the switch hides it");

		// One step back for each of them.
		this.steps.press(InputConstants.KEY_Z, CTRL);
		check(this.spot(this.first).visible(), "it is visible again");
		this.steps.clickRow("Reset");
		check(this.first.background.get() && this.first.padding.get() == 5 && this.first.side.get() == TestElement.Side.LEFT,
				"its options are as in the beginning");
		this.steps.press(InputConstants.KEY_Z, CTRL);
		check(!this.first.background.get() && this.first.padding.get() == 12 && this.first.side.get() == TestElement.Side.RIGHT,
				"options come back as well");
		this.steps.clickRow("Reset");
		this.steps.key(InputConstants.KEY_ESCAPE);
		this.closeEditor();
	}

	private void listsElements() {
		this.openEditor();
		this.steps.click("potent-client.hud.elements");
		this.context.waitTicks(2);
		List<String> rows = this.context.computeOnClient(game -> Steps.list(game).rows().stream().map(row -> row.getMessage().getString()).toList());
		check(rows.equals(List.of(SECOND, FIRST)), "all elements are in the list, by their names: " + rows);
		this.steps.clickRow(FIRST, 20, LEFT);
		check(!this.spot(this.first).visible() && !this.steps.hasRow("Shown"), "its switch hides an element");
		this.steps.clickRow(FIRST, 20, LEFT);
		check(this.spot(this.first).visible(), "and shows it again");
		this.steps.clickRow(FIRST, 120, LEFT);
		check(this.steps.hasRow("Shown"), "its name opens its options");
		this.steps.key(InputConstants.KEY_ESCAPE);
		check(this.steps.hasRow(SECOND), "Escape goes back to the list");
		this.steps.key(InputConstants.KEY_ESCAPE);
		check(this.isOpen(HudEditor.class) && this.isActive("gui.done"), "then to the editor");
		this.closeEditor();
	}

	/** The window has a card for each of them. */
	private void hasCards() {
		this.openPage("potent-client.page.hud");
		this.steps.clickRow(FIRST);
		check(!this.spot(this.first).visible() && this.saved().contains("\"visible\": false"), "a click hides it, and that is saved: " + this.saved());
		this.steps.clickRow(FIRST);
		check(this.spot(this.first).visible(), "another click shows it again");

		this.steps.clickRow(FIRST, 12, LEFT);
		check(this.steps.hasRow("Shown") && this.spot(this.first).visible(), "the icon at its end opens its options");
		this.steps.clickRow("Background");
		this.steps.slide("Size", 1);
		check(!this.first.background.get(), "its options can be changed here as well");
		near(this.spot(this.first).scale(), Spot.LARGEST, "and its size");
		this.steps.clickRow("Reset");
		check(this.first.background.get() && this.spot(this.first).equals(this.first.start()), "everything is as in the beginning");
		this.steps.slide("Size", 0.2);
		this.steps.clickRow("Shown");
		this.steps.click("gui.back");
		check(this.steps.hasRow(SECOND) && !this.spot(this.first).visible(), "the arrow goes back to the cards");

		this.steps.tabTo(FIRST);
		this.steps.key(InputConstants.KEY_SPACE);
		check(this.spot(this.first).visible() && this.steps.hasRow(SECOND), "the space key shows it");
		this.steps.key(InputConstants.KEY_RETURN);
		check(this.steps.hasRow("Shown"), "Enter opens its options");
		this.steps.key(InputConstants.KEY_ESCAPE);
		String at = this.context.computeOnClient(game -> Steps.list(game).getFocused() instanceof AbstractWidget card ? card.getMessage().getString() : "");
		check(at.equals(FIRST), "Escape goes back to its card, not to " + at);
		this.steps.clickRow(FIRST, 60, RIGHT);
		check(this.steps.hasRow("Shown"), "the right button opens its options as well");
		this.steps.clickRow("Reset");
		this.done();
	}

	private String saved() {
		try {
			return Files.readString(PotentClient.folder().resolve("hud-layout.json"));
		} catch (IOException e) {
			throw new AssertionError(e);
		}
	}

	private void keepsItsPlaceInOtherWindows() {
		this.openEditor();
		double[] screen = this.screen();
		HudBox box = this.box(this.first);
		this.dragBy(screen[0] - box.right() - 5, screen[1] - box.bottom() - 5);
		check(this.spot(this.first).equals(new Spot(Anchor.BOTTOM_RIGHT, -4, -4, 1, true)), "it is in the other corner: " + this.spot(this.first));
		this.closeEditor();
		check(this.saved().contains("\"anchor\": \"bottom_right\""), "the place is saved: " + this.saved());
		for (int[] size : new int[][] {{1920, 1080, 2}, {854, 480, 1}, {320, 240, 1}, SIZE}) {
			this.steps.size(size);
			double[] now = this.screen();
			near(this.box(this.first).right(), now[0] - 4, "it is still in the corner on the right");
			near(this.box(this.first).bottom(), now[1] - 4, "it is still in the corner at the bottom");
			near(this.box(this.second).right(), now[0] - 4, "the other one is still at the right edge");
			near(this.box(this.second).top() + this.box(this.second).height() / 2, now[1] / 2, "the other one is still in the middle");
		}
	}

	/** @return how often the first element was drawn during some ticks */
	private int drawnMeanwhile() {
		this.context.waitTicks(2);
		int before = this.context.computeOnClient(game -> this.first.drawn);
		this.context.waitTicks(4);
		return this.context.computeOnClient(game -> this.first.drawn) - before;
	}

	private void isShownInTheWorld() {
		check(this.drawnMeanwhile() > 0, "the element is there while playing");
		for (int key : new int[] {InputConstants.KEY_F1, InputConstants.KEY_F3}) {
			this.steps.key(key);
			check(this.drawnMeanwhile() == 0, "the key hides the element: " + key);
			this.steps.key(key);
			check(this.drawnMeanwhile() > 0, "the key brings it back: " + key);
		}
		this.openPage("potent-client.page.hud");
		this.steps.clickRow("Show the HUD");
		this.done();
		check(this.drawnMeanwhile() == 0, "the HUD is switched off");
		this.openEditor();
		check(this.narration().contains("The HUD is switched off"), "the editor says so: " + this.narration());
		check(this.drawnMeanwhile() > 0, "but the elements can still be arranged");
		this.steps.click("potent-client.page.hud");
		this.context.waitForScreen(Hub.class);
		this.context.waitTick();
		this.steps.clickRow("Show the HUD");
		this.done();
		check(this.drawnMeanwhile() > 0, "the HUD is switched on");
	}

	/** The window can have a key as well. */
	private void opensWithItsKey() {
		this.openPage("controls.keybinds");
		this.steps.clickRow("Open mods and settings");
		this.steps.key(InputConstants.KEY_H);
		this.done();
		this.steps.key(InputConstants.KEY_H);
		this.context.waitForScreen(Hub.class);
		this.steps.key(InputConstants.KEY_H);
		check(this.isPlaying(), "the same key closes it");
	}

	private void survivesAMistake() {
		this.context.runOnClient(game -> this.second.broken = true);
		check(this.drawnMeanwhile() > 0, "the other element is still there");
		check(this.context.computeOnClient(game -> this.item(this.second).hasFailed()), "the one with the mistake is switched off");
		this.steps.screenshot("hud-mistake", SIZE);
		this.openEditor();
		this.context.waitTicks(10);
		this.steps.screenshot("hud-mistake-editor", SIZE);
		this.steps.click(SECOND, RIGHT);
		check(this.steps.hasRow("This element had an error, so it is off until the game starts again."), "its options say what has happened");
		this.steps.key(InputConstants.KEY_ESCAPE);
		this.steps.key(InputConstants.KEY_ESCAPE);
		check(this.isPlaying(), "the game goes on");
	}
}
