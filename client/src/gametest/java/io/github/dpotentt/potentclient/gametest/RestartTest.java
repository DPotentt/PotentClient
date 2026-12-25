package io.github.dpotentt.potentclient.gametest;

import static io.github.dpotentt.potentclient.gametest.Steps.check;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.dpotentt.potentclient.PotentClient;
import io.github.dpotentt.potentclient.feature.Features;
import io.github.dpotentt.potentclient.feature.Option;
import io.github.dpotentt.potentclient.hud.PotentHud;
import io.github.dpotentt.potentclient.ui.editor.HudEditor;
import io.github.dpotentt.potentclient.ui.hub.Hub;
import io.github.dpotentt.potentclient.ui.menu.MainMenu;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;

/**
 * What a player has changed is still there after the game was closed. This test needs two runs in the same folder:
 * the first one changes everything and writes down what it was, and the second one compares.
 */
public final class RestartTest extends GameTest {
	private static final Path NOTE = Path.of("before-the-restart.txt");
	private static final String FIRST = "Test element";

	@Override
	protected boolean isSpecial() {
		return true;
	}

	@Override
	protected void run() {
		this.steps.size(new int[] {1280, 720, 3});
		this.context.runOnClient(game -> {
			TestElement.removeOthers();
			PotentHud.register(TestElement.id("first"), TestElement.first());
			PotentHud.register(TestElement.id("second"), TestElement.second());
		});
		List<String> now = this.context.computeOnClient(RestartTest::describe);
		try {
			if (Files.exists(NOTE)) {
				check(now.equals(Files.readAllLines(NOTE)), "everything is as before the restart: " + now + ", not " + Files.readAllLines(NOTE));
				System.out.println("Potent Client's restart test: the second run has found " + now);
			} else {
				this.changeEverything();
				List<String> changed = this.context.computeOnClient(RestartTest::describe);
				for (int i = 0; i < now.size(); i++) {
					check(!now.get(i).equals(changed.get(i)), "this has changed: " + now.get(i));
				}
				Files.write(NOTE, changed);
			}
		} catch (IOException e) {
			throw new AssertionError(e);
		}
	}

	private static List<String> describe(Minecraft game) {
		List<String> all = new ArrayList<>();
		PotentHud.layout().remember().forEach((id, saved) -> all.add(id + " " + saved));
		all.add("light " + Features.LIGHT.isOn());
		all.add("zoom " + Features.ZOOM.options().stream().map(option -> option.key() + "=" + Hidden.get(Option.class, option, "value")).toList());
		all.add("animations " + PotentClient.settings().animations);
		all.add("view bobbing " + game.options.bobView().get());
		all.add("jump " + game.options.keyJump.saveString());
		return all;
	}

	private void changeEverything() {
		this.context.setScreen(() -> new Hub(null, Hub.Place.WORLD));
		this.context.waitTicks(3);
		this.steps.clickRow("Full brightness", 70, InputConstants.MOUSE_BUTTON_LEFT);
		this.context.setScreen(() -> new Hub(null, Hub.Place.PLAYING));
		this.context.waitTicks(3);
		this.steps.clickRow("Zoom", 12, InputConstants.MOUSE_BUTTON_LEFT);
		this.context.waitTicks(3);
		this.steps.slide("Strength", 1);
		this.context.setScreen(MainMenu::new);
		this.context.waitTick();

		this.openPage("potent-client.name");
		this.steps.clickRow("Animations");
		this.steps.click("controls.keybinds");
		this.steps.clickRow("Jump");
		this.steps.key(InputConstants.KEY_K);
		this.steps.search("bobbing");
		this.steps.clickRow("View Bobbing");
		this.steps.key(InputConstants.KEY_ESCAPE);

		this.steps.goTo("potent-client.page.hud");
		this.steps.click("potent-client.hud.edit");
		this.context.waitForScreen(HudEditor.class);
		this.context.waitTicks(2);
		double[] from = this.steps.pointAt(FIRST);
		this.steps.drag(from[0], from[1], from[0] + 61, from[1] + 47);
		this.steps.drop();
		this.steps.click(FIRST, InputConstants.MOUSE_BUTTON_RIGHT);
		this.context.waitTicks(2);
		this.steps.clickRow("Background");
		this.steps.slide("Padding", 1);
		this.steps.clickRow("Icon");
		this.steps.slide("Size", 0.5);
		this.steps.key(InputConstants.KEY_ESCAPE);
		this.steps.tabTo("Second element");
		this.steps.key(InputConstants.KEY_DELETE);

		// The player closes the window while the editor is still open. This is how the game leaves everything then.
		this.context.runOnClient(Minecraft::disconnectWithProgressScreen);
		this.context.waitTick();
		check(!this.isOpen(HudEditor.class) && !this.isOpen(Hub.class), "the editor is closed");
		this.context.setScreen(MainMenu::new);
		this.context.waitTick();
	}
}
