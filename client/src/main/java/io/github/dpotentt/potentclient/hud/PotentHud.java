package io.github.dpotentt.potentclient.hud;

import io.github.dpotentt.potentclient.PotentClient;
import io.github.dpotentt.potentclient.feature.Features;
import io.github.dpotentt.potentclient.hud.elements.OwnElements;
import io.github.dpotentt.potentclient.modules.Modules;
import io.github.dpotentt.potentclient.settings.SavedFile;
import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.editor.HudEditor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.resources.Identifier;

/** Potent Client's HUD, with its own elements and those that mods add. */
public final class PotentHud {
	private static final HudLayout LAYOUT = new HudLayout(new SavedFile<>(PotentClient.folder().resolve("hud-layout.json"),
			HudFile.FORMAT, HudFile.class, HudFile::new));

	private PotentHud() {
	}

	/**
	 * Adds an element to the HUD, best while the game starts. The player can arrange it from then on.
	 *
	 * @param id with the name of the mod, such as {@code my-mod:clock}
	 * @throws IllegalArgumentException if there already is an element with this id
	 */
	public static void register(Identifier id, HudElement element) {
		LAYOUT.add(id, element);
	}

	/** Called when the game starts. */
	public static void addOwnElements() {
		OwnElements.addTo(LAYOUT);
	}

	/** Called 20 times a second (see MinecraftMixin). */
	public static void tick(Minecraft game) {
		if (game.player != null && game.level != null) {
			OwnElements.tick(game, PotentClient.settings().hud);
		}
	}

	public static HudLayout layout() {
		return LAYOUT;
	}

	/** Called for every picture with a world, after the game has drawn its own HUD (see HudMixin). */
	public static void draw(GuiGraphicsExtractor graphics) {
		if (Features.WAYPOINTS.isOn()) {
			Features.WAYPOINTS.draw(graphics);
		}
		Minecraft game = Minecraft.getInstance();
		Screen screen = game.gui.screen();
		// The F1 key hides everything, and the debug screen needs the room. The editor draws the elements itself.
		if (game.gui.hud.isHidden() || game.debugEntries.isOverlayVisible()
				|| screen instanceof LevelLoadingScreen || screen instanceof HudEditor) {
			return;
		}
		graphics.nextStratum();
		Modules.draw(graphics);
		if (!PotentClient.settings().hud) {
			return;
		}
		HudFrame frame = new HudFrame(Canvas.of(graphics), graphics.deltaTracker().getGameTimeDeltaPartialTick(false), false);
		for (HudItem item : LAYOUT.items()) {
			if (item.isShown()) {
				HudBox box = item.measure(frame, graphics.guiWidth(), graphics.guiHeight());
				if (box != null) {
					item.draw(frame, box);
				}
			}
		}
	}
}
