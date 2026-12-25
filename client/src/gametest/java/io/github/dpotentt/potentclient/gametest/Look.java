package io.github.dpotentt.potentclient.gametest;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.dpotentt.potentclient.PotentClient;
import io.github.dpotentt.potentclient.feature.Feature;
import io.github.dpotentt.potentclient.feature.Features;
import io.github.dpotentt.potentclient.hud.Anchor;
import io.github.dpotentt.potentclient.hud.HudItem;
import io.github.dpotentt.potentclient.hud.PotentHud;
import io.github.dpotentt.potentclient.hud.Spot;
import io.github.dpotentt.potentclient.ui.editor.HudEditor;
import io.github.dpotentt.potentclient.ui.hub.Hub;
import io.github.dpotentt.potentclient.ui.menu.MainMenu;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MusicToastDisplayState;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.renderer.Panorama;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.Musics;
import net.minecraft.sounds.SoundSource;

/**
 * Not a test: takes pictures of the screens named in -Plook, separated by commas, and ends the game. Something like
 * {@code @1920x1080x4} among the names is the size of the window and the GUI scale, if it should be another one.
 * With {@code still} nothing moves.
 */
public final class Look implements FabricClientGameTest {
	private static final List<String> WANTED = List.of(System.getProperty("potent.look", "").split(","));
	private static final List<int[]> SIZES = sizes();

	/** What the button with the player's name says to the narrator. */
	private static final String ACCOUNT = "Playing as Player";

	private static List<int[]> sizes() {
		List<int[]> wanted = WANTED.stream().filter(name -> name.startsWith("@"))
				.map(name -> Arrays.stream(name.substring(1).split("x")).mapToInt(Integer::parseInt).toArray()).toList();
		return !wanted.isEmpty() ? wanted
				: List.of(new int[] {640, 480, 1}, new int[] {960, 540, 2}, new int[] {1280, 720, 3}, new int[] {1920, 1080, 4});
	}

	/** Whether the real tests are left out this time. */
	static boolean only() {
		return !WANTED.contains("");
	}

	@Override
	public void runTest(ClientGameTestContext context) {
		if (!only()) {
			return;
		}
		Steps steps = new Steps(context);
		context.waitForScreen(TitleScreen.class);
		context.waitTicks(30);
		if (WANTED.contains("still")) {
			// Nothing moves, so that pictures from before and after a change can be compared.
			PotentClient.settings().animations = false;
			context.runOnClient(game -> {
				game.options.panoramaSpeed().set(0.0);
				game.options.hideSplashTexts().set(true);
				Hidden.set(Panorama.class, game.gameRenderer.panorama(), "spin", 30f);
			});
		}
		if (WANTED.contains("kit")) {
			this.show(context, steps, "kit", KitScreen::new);
		}
		if (WANTED.contains("loading")) {
			steps.size(SIZES.getFirst());
			context.runOnClient(game -> game.reloadResourcePacks());
			for (int i = 1; i <= 3; i++) {
				context.waitTicks(9);
				steps.screenshot("loading-" + i, SIZES.getFirst());
			}
			context.waitFor(game -> game.gui.overlay() == null);
		}
		if (WANTED.contains("main")) {
			this.show(context, steps, "main", null);
		}
		if (WANTED.contains("main-behind")) {
			this.show(context, steps, "main-behind-worlds", () -> new net.minecraft.client.gui.screens.worldselection.SelectWorldScreen(new MainMenu()));
			this.show(context, steps, "main-behind-hub", () -> new Hub(new MainMenu(), Hub.Place.CLIENT));
		}
		if (WANTED.contains("main-looks")) {
			steps.size(SIZES.getFirst());
			for (double[] point : new double[][] {{0.02, 0.02}, {0.2, 0.05}, {0.98, 0.02}, {0.02, 0.98}, {0.2, 0.97}, {0.98, 0.98}}) {
				context.getInput().setCursorPos(point[0] * SIZES.getFirst()[0], point[1] * SIZES.getFirst()[1]);
				context.waitTicks(20);
				context.takeScreenshot("main-looks-" + point[0] + "-" + point[1]);
			}
		}
		if (WANTED.contains("main-accounts")) {
			for (int[] size : SIZES) {
				steps.size(size);
				steps.click(ACCOUNT);
				context.waitTicks(10);
				steps.screenshot("main-accounts", size);
				steps.key(InputConstants.KEY_ESCAPE);
			}
		}
		this.fullMenu(context, steps, "main-full", false);
		this.fullMenu(context, steps, "main-full-news", true);
		this.hub(context, steps, "");
		if (WANTED.contains("edit-empty")) {
			Screen before = context.computeOnClient(game -> game.gui.screen());
			this.show(context, steps, "edit-empty", () -> new HudEditor(before));
			context.setScreen(() -> before);
			context.waitTick();
		}
		if (WANTED.stream().anyMatch(name -> name.startsWith("pause") || name.startsWith("world-"))) {
			steps.enterWorld();
			context.waitTicks(40);
			if (WANTED.contains("pause")) {
				context.setScreen(() -> new PauseScreen(true));
				this.show(context, steps, "pause", null);
			}
			if (WANTED.contains("pause-music")) {
				context.runOnClient(game -> {
					game.options.musicToast().set(MusicToastDisplayState.PAUSE);
					game.options.getSoundSourceOptionInstance(SoundSource.MUSIC).set(0.5);
					game.getMusicManager().startPlaying(Musics.MENU);
				});
				context.waitTicks(10);
				context.setScreen(() -> new PauseScreen(true));
				this.show(context, steps, "pause-music", null);
			}
			this.ownHud(context, steps);
			this.showcase(context, steps);
			this.changes(context, steps);
			this.hub(context, steps, "world-");
			this.editor(context, steps);
			context.setScreen(() -> new PauseScreen(true));
			context.waitTicks(2);
			steps.leaveWorld();
		}
		context.setScreen(TitleScreen::new);
		context.waitTick();
	}

	private void fullMenu(ClientGameTestContext context, Steps steps, String name, boolean news) {
		if (!WANTED.contains(name)) {
			return;
		}
		for (int[] size : SIZES) {
			steps.size(size);
			FullMenu.open(context);
			if (news) {
				FullMenu.addNews(context);
			}
			context.getInput().setCursorPos(size[0] * 0.78, size[1] * 0.45);
			context.waitTicks(20);
			steps.screenshot(name, size);
		}
		FullMenu.removeNews(context);
		context.setScreen(MainMenu::new);
		context.waitTick();
	}

	/** The pages of the settings, each named like "hub-video", or "world-hub-video" to see it in a world. */
	private void hub(ClientGameTestContext context, Steps steps, String prefix) {
		for (Hub.Place place : Hub.Place.values()) {
			String name = prefix + "hub-" + place.name().toLowerCase(Locale.ROOT);
			if (WANTED.contains(name)) {
				Screen before = context.computeOnClient(game -> game.gui.screen());
				this.show(context, steps, name, () -> new Hub(before, place));
				context.setScreen(() -> before);
				context.waitTick();
			}
		}
		this.used(context, steps, prefix + "used-search", Hub.Place.VIDEO, () -> steps.search("fov"));
		this.used(context, steps, prefix + "used-mod", Hub.Place.MODS, () -> steps.clickRow("Potent Client"));
		for (Feature feature : Features.all()) {
			this.used(context, steps, prefix + "feature-" + feature.id(), Hub.Place.valueOf(feature.group().name()),
					() -> steps.clickRow(feature.name().getString(), 12, InputConstants.MOUSE_BUTTON_LEFT));
		}
		this.used(context, steps, prefix + "used-color", Hub.Place.SCREEN, () -> {
			steps.clickRow("Loading screen", 12, InputConstants.MOUSE_BUTTON_LEFT);
			context.waitTicks(3);
			steps.clickRow("Background colour");
		});
		this.used(context, steps, prefix + "used-key", Hub.Place.KEYS, () -> {
			context.runOnClient(game -> game.options.keySprint.setKey(game.options.keyShift.getDefaultKey()));
			steps.clickRow("Jump");
		});
	}

	/** Everything that Potent Client can show while playing, one below the other. */
	private void ownHud(ClientGameTestContext context, Steps steps) {
		if (!WANTED.contains("world-elements")) {
			return;
		}
		Stage.command(context, "gamemode survival @a");
		for (String item : List.of("armor.head with diamond_helmet[damage=100]", "armor.chest with iron_chestplate[damage=230]", "armor.legs with diamond_leggings",
				"armor.feet with golden_boots[damage=50]", "weapon.offhand with totem_of_undying", "hotbar.0 with diamond_sword[damage=700]",
				"hotbar.1 with arrow 48", "hotbar.2 with golden_apple 7", "inventory.3 with ender_pearl 12", "inventory.14 with oak_planks 64")) {
			Stage.command(context, "item replace entity @a " + item);
		}
		Stage.command(context, "effect give @a speed 95 1");
		Stage.command(context, "effect give @a fire_resistance 9");
		Stage.command(context, "effect give @a night_vision infinite");
		context.runOnClient(game -> {
			float x = 4;
			float y = 4;
			for (HudItem item : PotentHud.layout().items()) {
				boolean wide = List.of("compass", "inventory", "looked_at").contains(item.id().getPath());
				item.spot(new Spot(Anchor.TOP_LEFT, x, y, 1, true));
				y += item.id().getPath().matches("coordinates|armor|effects|keystrokes") ? 90 : wide ? 72 : item.id().getPath().equals("horse_stats") ? 44 : 31;
				if (y > 260) {
					y = 4;
					x += 115;
				}
			}
		});
		context.getInput().holdKey(InputConstants.KEY_W);
		this.show(context, steps, "world-elements", () -> null);
		context.runOnClient(game -> PotentClient.settings().hudBackgrounds = io.github.dpotentt.potentclient.hud.Backgrounds.SQUARE);
		this.show(context, steps, "world-elements-square", () -> null);
		context.runOnClient(game -> {
			PotentClient.settings().hudBackgrounds = io.github.dpotentt.potentclient.hud.Backgrounds.NONE;
			PotentHud.layout().items().stream().filter(item -> item.id().getPath().equals("armor")).findFirst().orElseThrow().element().options().forEach(option -> {
				if (option.key().equals("layout")) {
					option.read(new com.google.gson.JsonPrimitive("level"));
				} else if (option.key().equals("held_durability")) {
					option.read(new com.google.gson.JsonPrimitive(false));
				}
			});
		});
		this.show(context, steps, "world-elements-none", () -> null);
		context.runOnClient(game -> PotentHud.layout().items().stream().filter(item -> item.id().getPath().equals("armor")).findFirst().orElseThrow().element().options()
				.stream().filter(option -> option.key().equals("numbers")).forEach(option -> option.read(new com.google.gson.JsonPrimitive("above"))));
		this.show(context, steps, "world-elements-above", () -> null);
		context.runOnClient(game -> PotentHud.layout().items().stream().filter(item -> item.id().getPath().equals("armor")).findFirst().orElseThrow().element().options()
				.stream().filter(option -> option.key().equals("slots")).forEach(option -> option.read(new com.google.gson.JsonPrimitive(false))));
		this.show(context, steps, "world-elements-above-plain", () -> null);
		context.runOnClient(game -> PotentClient.settings().hudBackgrounds = io.github.dpotentt.potentclient.hud.Backgrounds.ROUNDED);
		context.getInput().releaseKey(InputConstants.KEY_W);
		this.show(context, steps, "world-elements-editor", () -> new HudEditor(null));
		context.runOnClient(game -> PotentHud.layout().reset());
		this.show(context, steps, "world-elements-start", () -> null);
	}

	/** What the features do with the screen of the game. */
	private void showcase(ClientGameTestContext context, Steps steps) {
		if (!WANTED.contains("world-showcase")) {
			return;
		}
		for (String command : List.of("gamemode survival @a", "time set noon", "item replace entity @a weapon.mainhand with golden_carrot 5",
				"item replace entity @a inventory.4 with golden_apple 3",
				"item replace entity @a inventory.5 with purple_shulker_box[container=[{slot:0,item:{id:diamond,count:64}},{slot:1,item:{id:diamond,count:64}},{slot:12,item:{id:elytra}},{slot:26,item:{id:iron_ingot,count:9}}]]",
				"item replace entity @a inventory.6 with netherite_pickaxe[damage=1200]",
				"effect give @a speed 95 1", "effect give @a wither 8", "effect give @a regeneration 8 2",
				"scoreboard objectives add test dummy \"POTENT\"", "scoreboard objectives setdisplay sidebar test",
				"scoreboard players set Kills test 4", "scoreboard players set Deaths test 2", "bossbar add potent:one \"The Ender Dragon\"",
				"bossbar set potent:one players @a", "bossbar set potent:one value 60")) {
			Stage.command(context, command);
		}
		context.runOnClient(game -> {
			var player = game.getSingleplayerServer().getPlayerList().getPlayers().getFirst();
			game.getSingleplayerServer().executeIfPossible(() -> {
				player.getFoodData().setFoodLevel(9);
				player.getFoodData().setSaturation(5.5f);
				player.setHealth(9);
			});
			Features.CROSSHAIR.turn(true);
			Features.SCOREBOARD.turn(true);
			Features.BOSS_BARS.turn(true);
			Features.LOW_HEALTH.turn(true);
			for (int i = 0; i < 3; i++) {
				game.gui.hud.getChat().addClientSystemMessage(Component.literal("The same thing again"));
			}
		});
		context.waitTicks(10);
		this.show(context, steps, "world-showcase", () -> null);
		steps.key(InputConstants.KEY_F3);
		this.show(context, steps, "world-showcase-f3", () -> null);
		steps.key(InputConstants.KEY_F3);
		context.setScreen(() -> new InventoryScreen(Minecraft.getInstance().player));
		context.waitTicks(5);
		for (int slot : new int[] {4, 5, 6}) {
			int[] size = SIZES.getFirst();
			steps.size(size);
			// The first slot of the inventory is at 8, 84 in a picture of 176 x 166.
			double x = size[0] / 2.0 / size[2] - 88 + 16 + slot * 18;
			double y = size[1] / 2.0 / size[2] - 83 + 92;
			context.getInput().setCursorPos(x * size[2], y * size[2]);
			context.waitTicks(5);
			steps.screenshot("world-showcase-tooltip-" + slot, size);
		}
		int number = 0;
		for (var values : List.of(java.util.Map.of("box_size", "0.7", "box_shape", "chest", "box_used", "true", "box_order", "most", "box_columns", "5"),
				java.util.Map.of("box_size", "1.4", "box_shape", "none", "box_compact", "true", "box_used", "true"),
				java.util.Map.of("box_colored", "false", "box_shape", "rounded", "border_color", "#FFFACC15", "box_empty", "false", "box_counts", "false"))) {
			context.runOnClient(game -> {
				Features.BOX_PREVIEW.reset();
				Features.BOX_PREVIEW.options().stream().filter(option -> values.containsKey(option.key())).forEach(option -> {
					String value = values.get(option.key());
					option.read(value.matches("true|false") ? new com.google.gson.JsonPrimitive(Boolean.valueOf(value))
							: value.matches("[0-9.]+") ? new com.google.gson.JsonPrimitive(Double.valueOf(value)) : new com.google.gson.JsonPrimitive(value));
				});
			});
			int[] size = SIZES.getFirst();
			context.getInput().setCursorPos(size[0] / 2.0 - 88.0 * size[2] + (16 + 5 * 18) * size[2], size[1] / 2.0 + 9.0 * size[2]);
			context.waitTicks(5);
			steps.screenshot("world-showcase-box-" + ++number, size);
		}
		context.setScreen(() -> null);
		context.runOnClient(game -> Features.all().forEach(Feature::reset));
	}

	/** What the features change about the world and about playing. */
	private void changes(ClientGameTestContext context, Steps steps) {
		if (!WANTED.contains("world-changes")) {
			return;
		}
		context.waitFor(game -> game.player.onGround(), 200);
		for (String command : List.of("gamemode survival @a", "time set noon", "execute at @p run fill ~-20 ~-1 ~-20 ~20 ~-1 ~20 grass_block",
				"execute at @p run fill ~-20 ~ ~-20 ~20 ~7 ~20 air", "item replace entity @a weapon.mainhand with diamond_sword",
				"execute at @p run setblock ~ ~ ~3 chest", "execute at @p run summon tnt ~3 ~ ~6 {fuse:4000}",
				"execute at @p run summon pig ~-3 ~ ~6 {NoAI:1b,Health:20f}")) {
			Stage.command(context, command);
		}
		context.runOnClient(game -> {
			game.player.setYRot(0);
			game.player.setXRot(20);
			Features.TNT_TIMER.turn(true);
			Features.BLOCK_OUTLINE.turn(true);
			Features.HIT_COLOR.turn(true);
			Features.WAYPOINTS.add();
			var place = Features.WAYPOINTS.here().getLast();
			place.name = "Home";
			place.z += 16;
			place.x += 6;
			place.y += 3;
		});
		Stage.command(context, "damage @e[type=pig,limit=1,sort=nearest] 1");
		this.show(context, steps, "world-changes", () -> null);
		context.runOnClient(game -> {
			var other = Features.WAYPOINTS.add();
			other.name = "Village";
			other.symbol = "\uD83C\uDFE0";
			var grave = Features.WAYPOINTS.add();
			grave.name = "Last death";
			grave.symbol = "X";
			grave.death = true;
			grave.color = 0xFFF87171;
			grave.z += 14;
			var mine = Features.WAYPOINTS.add();
			mine.name = "Diamonds";
			mine.symbol = "\u26CF";
			mine.z += 20;
			mine.x += 2;
			mine.y += 5;
			other.z += 25;
			other.x -= 6;
			Features.WAYPOINTS.options().stream().filter(option -> option.key().equals("waypoint_label"))
					.forEach(option -> option.read(new com.google.gson.JsonPrimitive("always")));
		});
		this.show(context, steps, "world-changes-labels", () -> null);
		this.show(context, steps, "world-changes-new", () -> new io.github.dpotentt.potentclient.ui.hub.WaypointScreen(Features.WAYPOINTS.draft()));
		if (WANTED.contains("world-changes")) {
			steps.clickRow("Emoji");
			this.show(context, steps, "world-changes-emojis", null);
		}
		context.runOnClient(game -> Features.WAYPOINTS.here().forEach(waypoint -> waypoint.shown = false));
		context.runOnClient(game -> game.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK));
		Stage.command(context, "damage @e[type=pig,limit=1,sort=nearest] 1");
		this.show(context, steps, "world-changes-behind", () -> null);
		context.runOnClient(game -> game.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_FRONT));
		Stage.command(context, "scoreboard objectives add tab dummy");
		Stage.command(context, "scoreboard objectives setdisplay list tab");
		context.getInput().holdKey(InputConstants.KEY_TAB);
		this.show(context, steps, "world-changes-list", () -> null);
		context.getInput().releaseKey(InputConstants.KEY_TAB);
		context.runOnClient(game -> {
			game.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
			Features.SKY_TIME.turn(true);
			Features.SKY_TIME.options().stream().filter(option -> option.key().equals("time_hour")).findFirst()
					.ifPresent(option -> ((io.github.dpotentt.potentclient.feature.Option.Range) option).set(0f));
		});
		context.waitTicks(10);
		this.show(context, steps, "world-changes-night", () -> null);
		context.runOnClient(game -> Features.LIGHT.turn(true));
		context.waitTicks(10);
		this.show(context, steps, "world-changes-light", () -> null);
		context.runOnClient(game -> Features.LIGHT.turn(false));
		context.getInput().holdKey(InputConstants.KEY_C);
		context.waitTicks(20);
		this.show(context, steps, "world-changes-zoom", () -> null);
		context.getInput().releaseKey(InputConstants.KEY_C);
		context.runOnClient(game -> {
			List.copyOf(Features.WAYPOINTS.here()).forEach(Features.WAYPOINTS::remove);
			Features.all().forEach(Feature::reset);
		});
	}

	/** The HUD editor in a world, with elements that only exist in the tests. */
	private void editor(ClientGameTestContext context, Steps steps) {
		if (WANTED.contains("world-edit-empty")) {
			this.show(context, steps, "world-edit-empty", () -> new HudEditor(null));
		}
		if (WANTED.stream().noneMatch(name -> name.startsWith("world-edit") && !name.endsWith("empty"))) {
			return;
		}
		context.runOnClient(game -> {
			TestElement.removeOthers();
			PotentHud.register(TestElement.id("first"), TestElement.first());
			PotentHud.register(TestElement.id("second"), TestElement.second());
		});
		if (WANTED.contains("world-edit")) {
			this.show(context, steps, "world-edit", () -> new HudEditor(null));
		}
		if (WANTED.contains("world-edit-play")) {
			this.show(context, steps, "world-edit-play", () -> null);
		}
		if (WANTED.contains("world-edit-options")) {
			context.setScreen(() -> new HudEditor(null));
			context.waitTicks(3);
			steps.click("Test element", InputConstants.MOUSE_BUTTON_RIGHT);
			this.show(context, steps, "world-edit-options", null);
		}
		if (WANTED.contains("world-edit-list")) {
			context.setScreen(() -> new HudEditor(null));
			context.waitTicks(3);
			steps.click("potent-client.hud.elements");
			this.show(context, steps, "world-edit-list", null);
		}
		if (WANTED.contains("world-edit-cards")) {
			this.show(context, steps, "world-edit-cards", () -> new Hub(new HudEditor(null), Hub.Place.HUD));
		}
		if (WANTED.contains("world-edit-card")) {
			context.setScreen(() -> new Hub(new HudEditor(null), Hub.Place.HUD));
			context.waitTicks(3);
			steps.clickRow("Test element", 12, InputConstants.MOUSE_BUTTON_LEFT);
			this.show(context, steps, "world-edit-card", null);
		}
		if (WANTED.contains("world-edit-drag")) {
			context.setScreen(() -> new HudEditor(null));
			for (int[] size : SIZES) {
				steps.size(size);
				context.waitTicks(3);
				double[] from = steps.pointAt("Test element");
				steps.drag(from[0], from[1], size[0] * 0.46 / size[2], size[1] * 0.49 / size[2]);
				context.waitTicks(5);
				steps.screenshot("world-edit-drag", size);
				steps.drop();
				context.waitTicks(8);
				steps.screenshot("world-edit-dropped", size);
				context.runOnClient(game -> PotentHud.layout().reset());
				context.waitTick();
			}
		}
	}

	/** A page of the settings after the player has done something there. */
	private void used(ClientGameTestContext context, Steps steps, String name, Hub.Place place, Runnable action) {
		if (WANTED.contains(name)) {
			Screen before = context.computeOnClient(game -> game.gui.screen());
			context.setScreen(() -> new Hub(before, place));
			steps.size(SIZES.getLast());
			context.waitTicks(5);
			action.run();
			context.waitTicks(5);
			this.show(context, steps, name, null);
			context.setScreen(() -> before);
			context.waitTick();
		}
	}

	/** @param screen what to open, or nothing if it is already there */
	private void show(ClientGameTestContext context, Steps steps, String name, Supplier<Screen> screen) {
		if (screen != null) {
			context.setScreen(screen);
		}
		for (int[] size : SIZES) {
			steps.size(size);
			// Somewhere on the right, where nothing but the background reacts.
			context.getInput().setCursorPos(size[0] * 0.78, size[1] * 0.45);
			context.waitTicks(12);
			steps.screenshot(name, size);
		}
	}
}
