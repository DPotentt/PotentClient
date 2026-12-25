package io.github.dpotentt.potentclient.gametest;

import static io.github.dpotentt.potentclient.gametest.Steps.check;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.dpotentt.potentclient.feature.Features;
import io.github.dpotentt.potentclient.ui.editor.HudEditor;
import io.github.dpotentt.potentclient.ui.hub.Hub;
import io.github.dpotentt.potentclient.ui.hub.WaypointScreen;
import io.github.dpotentt.potentclient.ui.menu.MainMenu;
import io.github.dpotentt.potentclient.ui.widget.ScrollList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.client.gui.screens.Screen;

/** Every screen in windows of all sizes, from the smallest that the game allows up to 4K. */
public final class SizesTest extends GameTest {
	/** The size of the window in real pixels, and a GUI scale that the game allows for it. */
	private static final List<int[]> SIZES = List.of(
			new int[] {320, 240, 1},
			new int[] {640, 480, 2},
			new int[] {854, 480, 1},
			new int[] {854, 480, 2},
			new int[] {1280, 720, 1},
			new int[] {1280, 720, 2},
			new int[] {1280, 720, 3},
			new int[] {1366, 768, 3},
			new int[] {1920, 1080, 1},
			new int[] {1920, 1080, 2},
			new int[] {1920, 1080, 3},
			new int[] {1920, 1080, 4},
			new int[] {2560, 1440, 5},
			new int[] {3840, 2160, 1},
			new int[] {3840, 2160, 4},
			new int[] {3840, 2160, 9});

	@Override
	protected void run() {
		for (int[] size : SIZES) {
			this.steps.size(size);
			// Where no hint can appear.
			this.context.getInput().setCursorPos(0, 0);
			this.look("the main menu", size, MainMenu::new);
			this.accounts(size);
			Screen menu = this.context.computeOnClient(game -> game.gui.screen());
			for (Hub.Place place : Hub.Place.values()) {
				this.look("the settings, " + place, size, () -> new Hub(menu, place));
			}
			this.look("the HUD editor", size, () -> new HudEditor(menu));
			FullMenu.open(this.context);
			this.look("the main menu of the full game", size, null);
			this.context.runOnClient(game -> Layout.hasRoomForTheCharacter(game, where("the main menu of the full game", size)));
			this.context.setScreen(() -> menu);
			this.context.waitTick();
		}
		this.steps.size(new int[] {1280, 720, 3});
		this.enterWorld();
		for (int[] size : SIZES) {
			this.steps.size(size);
			this.context.getInput().setCursorPos(0, 0);
			this.context.getInput().pressKey(InputConstants.KEY_ESCAPE);
			this.look("the pause menu", size, null);
			Screen menu = this.context.computeOnClient(game -> game.gui.screen());
			this.look("the settings in a world", size, () -> new Hub(menu, Hub.Place.MORE));
			this.look("the HUD editor in a world", size, () -> new HudEditor(menu));
			this.look("a new waypoint", size, () -> new WaypointScreen(Features.WAYPOINTS.draft()));
			this.context.setScreen(() -> null);
			this.context.waitTick();
		}
		this.steps.size(new int[] {1280, 720, 3});
		this.leaveWorld();
	}

	/** The list of accounts lies over the menu, so it can't be looked at together with it. */
	private void accounts(int[] size) {
		this.steps.click("Playing as Player");
		this.context.waitTicks(2);
		this.context.runOnClient(game -> {
			ScrollList list = Steps.list(game);
			Screen screen = game.gui.screen();
			String where = where("the list of accounts", size);
			check(list.getX() >= 0 && list.getY() >= 0 && list.getRight() <= screen.width && list.getBottom() <= screen.height,
					where + " is inside of the window");
			check(list.getHeight() > 40 && list.rows().size() == 2, where + " has room for its lines");
		});
		this.steps.key(InputConstants.KEY_ESCAPE);
		this.context.getInput().setCursorPos(0, 0);
	}

	private void look(String name, int[] size, Supplier<Screen> screen) {
		if (screen != null) {
			this.context.setScreen(screen);
		}
		this.context.waitTicks(2);
		this.context.runOnClient(game -> {
			Layout.inspect(game, where(name, size));
			Layout.reachWithTab(game, where(name, size));
		});
	}

	private static String where(String name, int[] size) {
		return name + " at " + size[0] + "×" + size[1] + ", scale " + size[2];
	}
}
