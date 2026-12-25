package io.github.dpotentt.potentclient.ui;

import io.github.dpotentt.potentclient.PotentClient;
import io.github.dpotentt.potentclient.settings.ClientSettings;
import io.github.dpotentt.potentclient.ui.editor.HudEditor;
import io.github.dpotentt.potentclient.ui.friends.FriendsScreen;
import io.github.dpotentt.potentclient.ui.hub.Hub;
import io.github.dpotentt.potentclient.ui.menu.MainMenu;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.client.InputType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.options.AccessibilityOptionsScreen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import org.jspecify.annotations.Nullable;

/** Which of the game's screens Potent Client shows in its own way (see GuiMixin). */
public final class OwnScreens {
	private OwnScreens() {
	}

	/** The game's own screens that somebody asked for. They have to stay as they are, also when they come back. */
	private static final Set<Screen> ORIGINALS = Collections.newSetFromMap(new WeakHashMap<>());

	/** Opens a screen of the game that otherwise would be replaced. */
	public static void openOriginal(Screen screen) {
		ORIGINALS.add(screen);
		Minecraft.getInstance().gui.setScreen(screen);
	}

	/**
	 * Each of our screens calls this when it is added. When it opens while playing, the game puts the mouse
	 * into the middle of the window. Nobody pointed at what is there, so nothing reacts to the mouse before it moves or clicks.
	 */
	public static void waitForMouse() {
		Minecraft game = Minecraft.getInstance();
		if (game.mouseHandler.isMouseGrabbed()) {
			game.setLastInputType(InputType.NONE);
			//? if <=26.3
			//- return;
			//? end
		}
		//? if <=26.3
		//- game.setLastInputType(InputType.MOUSE);
		//? end
	}

	//? if <=26.3
	//- /** Whether the game should notice that somebody uses the mouse as soon as it moves, as later versions do. */
	//- public static boolean followTheMouse() {
	//- 	Screen screen = Minecraft.getInstance().gui.screen();
	//- 	return screen instanceof HudEditor || screen instanceof Hub || screen instanceof FriendsScreen || screen instanceof MainMenu;
	//- }
	//? end

	/** Whether something of ours is where the crosshair would be, which can be seen through it. */
	public static boolean needTheMiddle() {
		Screen screen = Minecraft.getInstance().gui.screen();
		return screen instanceof HudEditor || screen instanceof Hub || screen instanceof FriendsScreen;
	}

	/** @return the screen to open: the given one, or ours for it. Screens of other mods stay as they are. */
	public static @Nullable Screen insteadOf(@Nullable Screen screen) {
		if (screen == null || ORIGINALS.contains(screen)) {
			return screen;
		}
		Hub hub = Hub.behind(screen);
		if (hub != null) {
			return hub;
		}
		ClientSettings settings = PotentClient.settings();
		// They can be switched off while they wait behind the settings.
		if (screen instanceof MainMenu && !settings.mainMenu) {
			return new TitleScreen();
		}
		if (screen.getClass() == TitleScreen.class && settings.mainMenu) {
			return new MainMenu();
		}
		if (screen.getClass() == OptionsScreen.class && settings.settingsMenu) {
			return new Hub(((OptionsScreen) screen).getLastScreen(), Hub.lastPlace(Hub.Section.SETTINGS));
		}
		// The main menu has an icon that leads to this page. From the game's own settings, its own page opens.
		if (screen.getClass() == AccessibilityOptionsScreen.class && settings.settingsMenu
				&& Minecraft.getInstance().gui.screen() instanceof MainMenu menu) {
			return new Hub(menu, Hub.Place.ACCESSIBILITY);
		}
		return screen;
	}
}
