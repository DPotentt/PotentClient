package io.github.dpotentt.potentclient.gametest;

import static io.github.dpotentt.potentclient.gametest.Steps.check;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.dpotentt.potentclient.PotentClient;
import io.github.dpotentt.potentclient.settings.ClientSettings;
import io.github.dpotentt.potentclient.ui.editor.HudEditor;
import io.github.dpotentt.potentclient.ui.hub.Hub;
import io.github.dpotentt.potentclient.ui.menu.MainMenu;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;

/** A test in the running game. All of them run after each other, or only some with -Ptests=MenuTest,HudTest. */
abstract class GameTest implements FabricClientGameTest {
	private static final List<String> WANTED = List.of(System.getProperty("potent.tests", "").split(","));

	protected ClientGameTestContext context;
	protected Steps steps;

	/** Whether this test runs only when it is asked for. */
	protected boolean isSpecial() {
		return false;
	}

	protected abstract void run();

	@Override
	public final void runTest(ClientGameTestContext context) {
		boolean wanted = WANTED.contains("") ? !this.isSpecial() && !Look.only() : WANTED.contains(this.getClass().getSimpleName());
		if (!wanted) {
			return;
		}
		this.context = context;
		this.steps = new Steps(context);
		context.waitForScreen(TitleScreen.class);
		// The title screen fades in.
		context.waitTicks(30);
		this.run();
		if (!this.isSpecial()) {
			this.tidyUp();
		}
		// tools/play.py waits for this. Not every game that stops without an error has come so far.
		PotentClient.LOG.info("{} is done", this.getClass().getSimpleName());
	}

	/** The next test finds everything as this one has found it. */
	private void tidyUp() {
		this.context.restoreDefaultGameOptions();
		this.context.runOnClient(game -> {
			for (KeyMapping key : game.options.keyMappings) {
				key.setKey(key.getDefaultKey());
			}
			KeyMapping.resetMapping();
			ClientSettings own = PotentClient.settings();
			own.mainMenu = true;
			own.settingsMenu = true;
			own.behindMenus = ClientSettings.Behind.VIDEO;
			own.animations = true;
			own.hud = true;
			own.hudSnapping = true;
			PotentClient.settingsChanged();
		});
		this.context.setScreen(MainMenu::new);
		this.context.waitTick();
		this.deleteWorld();
	}

	/** The main menu is different as long as there is a demo world, and this way its button for that has work as well. */
	private void deleteWorld() {
		if (this.canDeleteWorld()) {
			this.steps.click("menu.resetdemo");
			this.context.waitForScreen(ConfirmScreen.class);
			this.steps.click("selectWorld.deleteButton");
			this.context.waitForScreen(MainMenu.class);
			this.context.waitTick();
			check(!this.canDeleteWorld(), "the demo world is gone");
		}
	}

	private boolean canDeleteWorld() {
		return this.context.computeOnClient(game -> Steps.find(game, "menu.resetdemo").isActive());
	}

	/** Opens a page of the window with the key that players have for it. @param tab the translation key of its name */
	protected final void openPage(String tab) {
		this.openWindow();
		this.steps.goTo(tab);
	}

	/** While playing, there is a screen in between, with the world and the HUD. */
	protected final void openWindow() {
		this.steps.key(InputConstants.KEY_RSHIFT);
		this.context.waitTick();
		if (this.isOpen(HudEditor.class)) {
			this.context.waitTicks(2);
			this.steps.click("options.title");
		}
		this.context.waitForScreen(Hub.class);
	}

	/** Leaves the window, and the screen in between as well. */
	protected final void done() {
		this.steps.click("gui.done");
		this.context.waitTick();
		check(!this.isOpen(Hub.class), "the settings are closed");
		if (this.isOpen(HudEditor.class)) {
			this.steps.key(InputConstants.KEY_ESCAPE);
			check(this.context.computeOnClient(game -> game.gui.screen() == null), "the game goes on");
		}
	}

	protected final boolean isOpen(Class<? extends Screen> kind) {
		return this.context.computeOnClient(game -> kind.isInstance(game.gui.screen()));
	}

	/** Starts the demo's world, which is the only one that can be played without an account. */
	protected final void enterWorld() {
		this.steps.enterWorld();
	}

	protected final void leaveWorld() {
		this.context.setScreen(() -> new PauseScreen(true));
		this.context.waitTicks(2);
		this.steps.leaveWorld();
	}
}
