package io.github.dpotentt.potentclient.gametest;

import static io.github.dpotentt.potentclient.gametest.Steps.check;

import io.github.dpotentt.potentclient.PotentClient;
import io.github.dpotentt.potentclient.ui.menu.MainMenu;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.debug.DebugScreenEntries;
import net.minecraft.client.gui.components.debug.DebugScreenEntryStatus;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.Panorama;
import net.minecraft.client.tutorial.TutorialSteps;
import net.minecraft.commands.CommandSource;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;

/**
 * Not a test by itself: takes pictures of a world in which nothing moves, so that they are the same in every game. Two
 * games with different graphics backends show whether both draw the same: {@code tools/compare.py} says so. The names
 * of the scenes to take can follow in -Dpotent.scenes, separated by commas. With {@code world}, there are no pictures:
 * the game only prepares the world, which {@code tools/play.py} then gives to all others.
 */
public final class Scenes extends GameTest {
	private static final List<String> WANTED = List.of(System.getProperty("potent.scenes", "").split(","));
	private static final int[] SIZE = {1280, 720, 2};
	/** Where everything is built: far above the ground, close to where the demo begins. */
	private static final int BASE = 200;

	/** Blocks that are drawn in different ways, in rows from the front to the back. */
	private static final String[][] BLOCKS = {
		{"chest", "ender_chest", "trapped_chest", "barrel", "white_shulker_box", "purple_shulker_box", "red_bed[part=head,facing=south]",
			"enchanting_table", "lectern[facing=south]", "bell", "conduit", "decorated_pot",
			"oak_sign{front_text:{messages:['Potent','Client',{text:'purple',color:'light_purple'},'']}}",
			"birch_sign{front_text:{messages:['glowing','text','',''],color:'red',has_glowing_text:1b}}", "player_head", "dragon_head",
			"skeleton_skull", "white_banner{patterns:[{pattern:'minecraft:creeper',color:'purple'},{pattern:'minecraft:border',color:'black'}]}",
			"campfire", "soul_campfire", "spawner{SpawnData:{entity:{id:'minecraft:zombie'}}}", "lantern", "candle[lit=true,candles=3]", "torch"},
		{"white_stained_glass", "orange_stained_glass", "magenta_stained_glass", "light_blue_stained_glass", "yellow_stained_glass",
			"lime_stained_glass", "purple_stained_glass", "black_stained_glass", "tinted_glass", "glass", "glass_pane", "red_stained_glass_pane",
			"slime_block", "honey_block", "ice", "blue_ice", "nether_portal", "end_portal", "end_gateway", "bubble_column", "water", "lava",
			"frosted_ice", "powder_snow"},
		{"poppy", "short_grass", "fern", "vine[south=true]", "lily_pad", "cactus", "azalea", "oak_leaves", "cherry_leaves", "sugar_cane",
			"redstone_wire[power=15]", "redstone_torch", "repeater", "rail", "cobweb", "iron_bars", "pointed_dripstone", "amethyst_cluster",
			"sculk", "sculk_sensor", "sea_pickle[pickles=3]", "fire", "magma_block", "sea_lantern"}
	};

	/** Everything that lives. */
	private static final String[] MOBS = {
		"allay", "armadillo", "axolotl", "bat", "bee", "blaze", "bogged", "breeze", "camel", "cat", "cave_spider", "chicken", "cod",
		"copper_golem", "cow", "creaking", "creeper{powered:1b}", "dolphin", "donkey", "drowned", "enderman", "endermite", "evoker", "fox",
		"frog", "glow_squid", "goat", "guardian", "hoglin", "horse", "husk", "iron_golem", "llama", "magma_cube{Size:2}", "mooshroom",
		"ocelot", "panda", "parrot", "phantom", "pig", "piglin", "pillager", "polar_bear", "pufferfish", "rabbit", "salmon",
		"sheep{Color:10b}", "shulker", "silverfish", "skeleton", "slime{Size:2}", "sniffer", "snow_golem", "spider", "squid", "stray",
		"strider", "tadpole", "tropical_fish", "turtle", "vex", "villager", "vindicator", "warden", "witch", "wither_skeleton", "wolf",
		"zombie", "zombie_villager{VillagerData:{type:'minecraft:desert',profession:'minecraft:farmer',level:3}}", "zombified_piglin"
	};

	/** Everything else that isn't a block. */
	private static final String[] THINGS = {
		"item_frame{Facing:3b,Item:{id:'minecraft:clock'}}", "glow_item_frame{Facing:3b,Item:{id:'minecraft:filled_map'}}",
		"painting{facing:0b,variant:'minecraft:kebab'}",
		"armor_stand{ShowArms:1b,equipment:{head:{id:'minecraft:netherite_helmet',components:{enchantment_glint_override:true}},"
			+ "chest:{id:'minecraft:diamond_chestplate',components:{enchantment_glint_override:true}},legs:{id:'minecraft:leather_leggings'},"
			+ "feet:{id:'minecraft:golden_boots'},mainhand:{id:'minecraft:trident'},offhand:{id:'minecraft:shield'}}}",
		"armor_stand{equipment:{chest:{id:'minecraft:elytra'},mainhand:{id:'minecraft:diamond_sword',components:{enchantment_glint_override:true}}}}",
		"oak_boat", "minecart", "tnt_minecart", "tnt", "falling_block{BlockState:{Name:'minecraft:anvil'}}", "end_crystal",
		"text_display{text:{text:'Words in the world',color:'gold'},billboard:'center'}",
		"text_display{text:'without background',background:0,shadow:1b,see_through:1b,billboard:'center'}",
		"block_display{block_state:{Name:'minecraft:grass_block'}}", "item_display{item:{id:'minecraft:netherite_axe'}}", "experience_orb{Value:100}",
		"item{Item:{id:'minecraft:grass_block',count:40}}", "item{Item:{id:'minecraft:enchanted_golden_apple'}}", "arrow", "spectral_arrow", "trident",
		"firework_rocket", "ender_pearl", "eye_of_ender", "fireball", "dragon_fireball", "wither_skull", "shulker_bullet", "llama_spit",
		"evoker_fangs", "lightning_bolt", "egg"
	};

	/** Nothing moves, so nothing but the waiting depends on this. */
	public static final int TICKS_PER_SECOND = 100;

	/** What the game's texture animations and its random numbers do while the pictures are taken. */
	private static final boolean RUNNING = List.of(System.getProperty("potent.tests", "").split(",")).contains("Scenes");
	private static final AtomicLong SEED = new AtomicLong();
	private static volatile boolean animate;

	private final List<String> problems = Collections.synchronizedList(new ArrayList<>());

	/** Whether textures stay as they are. They would be at another step of their animation in each game. */
	public static boolean holdsTextures() {
		return RUNNING && !animate;
	}

	/** Whether everything that is random in the picture is the same in each game. */
	public static boolean holdsRandomness() {
		return RUNNING;
	}

	/** Whether the game's clock goes faster than usual. */
	public static boolean isHurrying() {
		return RUNNING;
	}

	public static long nextSeed() {
		return SEED.incrementAndGet() * 0x9E3779B97F4A7C15L;
	}

	@Override
	protected boolean isSpecial() {
		return true;
	}

	private static boolean wanted(String scene) {
		return WANTED.contains("") || WANTED.contains(scene);
	}

	@Override
	protected void run() {
		this.steps.size(SIZE);
		this.context.runOnClient(game -> {
			game.options.renderDistance().set(8);
			game.options.simulationDistance().set(5);
			game.options.cloudStatus().set(CloudStatus.FANCY);
			game.options.chunkSectionFadeInTime().set(0.0);
			game.options.glintSpeed().set(0.0);
			game.options.bobView().set(false);
			game.options.panoramaSpeed().set(0.0);
			game.options.hideSplashTexts().set(true);
			game.options.tutorialStep = TutorialSteps.NONE;
			game.getTutorial().setStep(TutorialSteps.NONE);
			Hidden.set(Panorama.class, game.gameRenderer.panorama(), "spin", 30f);
			// The same number of steps in every game, so that this part is seen as well.
			animate = true;
			for (int i = 0; i < 45; i++) {
				game.getAtlasManager().tick();
			}
			animate = false;
		});
		if (wanted("title")) {
			PotentClient.settings().mainMenu = false;
			this.context.setScreen(TitleScreen::new);
			this.context.waitTicks(60);
			this.picture("title");
			PotentClient.settings().mainMenu = true;
			this.context.setScreen(MainMenu::new);
			this.context.waitTicks(3);
		}
		this.steps.enterWorld();
		this.command("tick rate " + TICKS_PER_SECOND, "tick freeze", "gamemode spectator @p", "weather clear");
		if (WANTED.contains("world")) {
			this.prepareWorld();
			return;
		}
		this.holdClock();
		this.landscapes();
		this.weather();
		this.build();
		this.building("");
		this.screens();
		this.context.runOnClient(game -> game.options.improvedTransparency().set(true));
		this.command("gamemode spectator @p");
		this.building("better-");
		this.scene("better-water", "tp @p 30 110 30 -45 25");
		this.context.runOnClient(game -> game.options.improvedTransparency().set(false));
		// At the end, because things and mobs look a bit different after one has been away.
		this.otherWorlds();
		this.context.runOnClient(game -> hideHud(game, false));
		this.leaveWorld();
	}

	/** Clouds and weather move with the age of the world, which would be another one in each game. */
	private void holdClock() {
		this.onServer(server -> server.getWorldData().overworldData().setGameTime(5000));
	}

	/** The game places trees a bit differently each time it makes a world. So one is made for all, with these places. */
	private void prepareWorld() {
		this.command("gamerule advance_time false", "gamerule advance_weather false", "gamerule spawn_mobs false",
				"gamerule random_tick_speed 0", "gamerule max_block_modifications 1000000");
		for (String place : new String[] {"overworld run tp @p 30 110 30", "the_nether run tp @p 0 70 0", "the_end run tp @p 60 90 60",
			"the_end run tp @p 30 100 0", "overworld run tp @p 30 110 30"}) {
			this.command("execute in minecraft:" + place);
			this.waitForWorld();
			// Water that still has to flow does it now.
			this.step(60);
			this.command("kill @e[type=!player]");
		}
		this.leaveWorld();
	}

	/** Lets the world go on for a moment. What is random about that disappears again. */
	private void step(int ticks) {
		this.command("tick step " + ticks);
		this.context.waitTicks(ticks + 20);
		this.context.runOnClient(game -> game.particleEngine.clearParticles());
		this.holdClock();
	}

	/** The world as the demo has it. */
	private void landscapes() {
		this.context.runOnClient(game -> hideHud(game, true));
		this.command("time set 6000");
		this.scene("day", "tp @p 30 110 30 -45 25");
		this.scene("day-down", "tp @p 30 130 30 -45 80");
		this.command("time set 12700");
		this.scene("sunset", "tp @p 30 110 30 90 -5");
		this.command("time set 14500");
		this.scene("night", "tp @p 30 110 30 -90 -25");
		this.command("time set 6000");
	}

	/** Puts up everything that the next pictures show. */
	private void build() {
		if (WANTED.stream().allMatch(name -> List.of("title", "day", "day-down", "sunset", "night").contains(name))) {
			return;
		}
		List<String> commands = new ArrayList<>();
		this.command("tp @p 24 " + (BASE + 5) + " 24 180 20");
		this.waitForWorld();
		commands.add("fill 0 " + BASE + " -40 72 " + BASE + " 30 smooth_stone strict");
		for (int row = 0; row < BLOCKS.length; row++) {
			int y = BASE + 1 + row * 2;
			int z = 12 - row * 4;
			commands.add("fill 0 " + (y - 1) + " " + z + " 48 " + (y - 1) + " " + z + " white_concrete strict");
			for (int i = 0; i < BLOCKS[row].length; i++) {
				commands.add("setblock " + i * 2 + " " + y + " " + z + " " + BLOCKS[row][i] + " strict");
			}
		}
		// A beacon with its beam, and a pool to look into.
		commands.add("fill 23 " + (BASE + 1) + " -8 25 " + (BASE + 1) + " -6 iron_block");
		commands.add("setblock 24 " + (BASE + 2) + " -7 beacon");
		commands.add("setblock 24 " + (BASE + 3) + " -7 purple_stained_glass");
		commands.add("fill 52 " + (BASE - 5) + " 0 66 " + BASE + " 14 sandstone strict");
		commands.add("fill 53 " + (BASE - 4) + " 1 65 " + (BASE - 1) + " 13 water strict");
		commands.add("fill 53 " + BASE + " 1 65 " + BASE + " 13 air strict");
		commands.add("setblock 59 " + (BASE - 4) + " 7 sea_lantern strict");
		this.command(commands.toArray(String[]::new));
		// The beacon needs a while.
		this.step(100);

		commands.clear();
		// Only things that tick get older, and none of these does.
		for (int i = 0; i < MOBS.length; i++) {
			commands.add(summon(MOBS[i], 2 + i % 14 * 3, BASE + 1 + i / 14 * 3, -14 - i / 14 * 4));
		}
		for (int i = 0; i < THINGS.length; i++) {
			commands.add(summon(THINGS[i], 52 + i % 8 * 2.5, BASE + 1 + i / 8 * 2, -14 - i / 8 * 2));
		}
		commands.add("summon oak_boat 57 " + (BASE - 1) + ".6 5 {Rotation:[33.75f,0f]}");
		commands.add("summon sheep 62 " + (BASE + 1) + " 17 {NoAI:1b,leash:[I;64," + (BASE + 1) + ",18]}");
		SEED.set(0);
		this.command(commands.toArray(String[]::new));
	}

	/**
	 * The server sends angles in steps of 1/256 of a turn. With any other angle, things would turn a tiny bit in their first tick, or not,
	 * depending on what comes first: the message about it or the tick.
	 */
	private static String summon(String what, double x, double y, double z) {
		int data = what.indexOf('{');
		String kind = data < 0 ? what : what.substring(0, data);
		String more = data < 0 ? "}" : "," + what.substring(data + 1);
		return "summon " + kind + " " + x + " " + y + " " + z + " {NoAI:1b,NoGravity:1b,Silent:1b,Rotation:[22.5f,0f]" + more;
	}

	private void building(String prefix) {
		this.scene(prefix + "blocks", "tp @p 13 " + (BASE + 5) + " 22 180 12");
		this.scene(prefix + "blocks-right", "tp @p 36 " + (BASE + 5) + " 22 180 12");
		this.scene(prefix + "mobs", "tp @p 22 " + (BASE + 9) + " -1 180 8");
		this.scene(prefix + "things", "tp @p 61 " + (BASE + 4) + " -6 180 0");
		this.scene(prefix + "pool", "tp @p 59 " + (BASE + 3) + " 19 180 30");
		this.scene(prefix + "under-water", "tp @p 59 " + (BASE - 3) + ".5 12 180 0");
		this.scene(prefix + "in-lava", "tp @p 42 " + (BASE + 1) + ".6 8 180 0");
		if (wanted(prefix + "particles")) {
			List<String> commands = new ArrayList<>(List.of("tp @p 24 " + (BASE + 3) + " 24 180 0"));
			String[] kinds = {"flame", "cloud", "happy_villager", "heart", "note", "portal", "end_rod", "smoke", "dragon_breath{power:1}",
				"block{block_state:'minecraft:grass_block'}", "item{item:'minecraft:diamond'}", "dust{color:[1.0,0.0,1.0],scale:2.0}",
				"crit", "totem_of_undying", "flash{color:[1.0,1.0,1.0,1.0]}", "explosion"};
			for (int i = 0; i < kinds.length; i++) {
				commands.add("particle " + kinds[i] + " " + (18 + i % 8 * 1.7) + " " + (BASE + 3 + i / 8 * 2) + " 18 0.2 0.2 0.2 0 6 force");
			}
			// New particles appear with the next step.
			commands.add("tick step 1");
			SEED.set(1000);
			this.command(commands.toArray(String[]::new));
			this.waitForWorld();
			this.picture(prefix + "particles");
		}
	}

	/** Time has to pass for this. So it comes before there are mobs, which walk around then, and TNT. */
	private void weather() {
		if (!wanted("rain") && !wanted("snow")) {
			return;
		}
		this.command("weather rain");
		this.step(120);
		this.scene("rain", "tp @p 30 90 30 -45 10");
		this.command("weather clear");
		this.step(120);
	}

	/** What a player sees who isn't only looking around. */
	private void screens() {
		if (WANTED.stream().noneMatch(name -> name.isEmpty() || name.startsWith("play"))) {
			return;
		}
		List<String> items = List.of("diamond_sword[enchantment_glint_override=true]", "grass_block 64", "oak_stairs 12", "shield", "trident", "bow",
				"player_head", "chest", "purple_stained_glass 3");
		List<String> commands = new ArrayList<>(List.of("gamemode survival @p", "tp @p 24 " + (BASE + 1) + " 20 180 20"));
		for (int i = 0; i < items.size(); i++) {
			commands.add("item replace entity @p hotbar." + i + " with " + items.get(i));
		}
		commands.add("item replace entity @p weapon.offhand with filled_map");
		commands.add("item replace entity @p armor.head with diamond_helmet[enchantment_glint_override=true]");
		this.command(commands.toArray(String[]::new));
		this.context.runOnClient(game -> hideHud(game, false));
		this.context.waitTicks(80);
		this.scene("play");
		this.scene("play-block", "tp @p 24 " + (BASE + 1) + " 15 180 25");
		if (wanted("play-inventory")) {
			this.context.setScreen(() -> new InventoryScreen(Minecraft.getInstance().player));
			this.context.getInput().setCursorPos(700, 300);
			this.context.waitTicks(10);
			this.picture("play-inventory");
			this.context.setScreen(() -> null);
		}
		if (wanted("play-debug")) {
			this.context.runOnClient(game -> {
				hideHud(game, true);
				game.debugEntries.setStatus(DebugScreenEntries.ENTITY_HITBOXES, DebugScreenEntryStatus.ALWAYS_ON);
				game.debugEntries.setStatus(DebugScreenEntries.CHUNK_BORDERS, DebugScreenEntryStatus.ALWAYS_ON);
			});
			this.scene("play-debug", "gamemode spectator @p", "tp @p 22 " + (BASE + 9) + " -1 180 8");
			this.context.runOnClient(game -> {
				game.debugEntries.setStatus(DebugScreenEntries.ENTITY_HITBOXES, DebugScreenEntryStatus.NEVER);
				game.debugEntries.setStatus(DebugScreenEntries.CHUNK_BORDERS, DebugScreenEntryStatus.NEVER);
			});
		}
		if (wanted("play-numbers")) {
			// Everything that F3 can show. These are measurements, so the pictures are never the same.
			this.context.runOnClient(game -> {
				hideHud(game, false);
				game.debugEntries.setOverlayVisible(true);
				game.getDebugOverlay().toggleProfilerChart();
				game.getDebugOverlay().toggleFpsCharts();
			});
			this.scene("play-numbers");
			this.context.runOnClient(game -> {
				game.getDebugOverlay().toggleProfilerChart();
				game.getDebugOverlay().toggleFpsCharts();
				game.debugEntries.setOverlayVisible(false);
			});
		}
		this.context.runOnClient(game -> hideHud(game, true));
		this.command("gamemode spectator @p");
		this.scene("play-glowing", "execute as @e[type=!player] run data merge entity @s {Glowing:1b}", "tp @p 22 " + (BASE + 9) + " -1 180 8");
		this.command("execute as @e[type=!player] run data merge entity @s {Glowing:0b}");
		for (String kind : new String[] {"creeper", "spider", "enderman"}) {
			this.scene("play-as-" + kind, "spectate @e[type=" + kind + ",limit=1] @p");
		}
		this.command("execute as @p run spectate");
		this.scene("play-blind", "effect give @p blindness infinite 0 true", "tp @p 24 " + (BASE + 5) + " 22 180 12");
		if (wanted("play-blind")) {
			this.command("effect clear @p");
		}
	}

	private void otherWorlds() {
		this.scene("nether", "execute in minecraft:the_nether run tp @p 0 70 0 0 10");
		this.scene("end", "execute in minecraft:the_end run tp @p 60 90 60 135 20");
		this.scene("end-crystals", "execute in minecraft:the_end run tp @p 30 100 0 90 0");
	}

	/** Goes somewhere and takes a picture when everything is there. */
	private void scene(String name, String... commands) {
		if (wanted(name)) {
			this.command(commands);
			this.waitForWorld();
			this.picture(name);
		}
	}

	private void picture(String name) {
		this.context.runOnClient(game -> {
			game.gui.toastManager().clear();
			if (game.player != null) {
				// The eyes get used to the water, and the player breathes, even if the world stands still.
				Hidden.set(LocalPlayer.class, game.player, "waterVisionTime", 600);
				game.player.tickCount = 1000;
			}
		});
		this.context.takeScreenshot(name);
	}

	private static void hideHud(Minecraft game, boolean hidden) {
		if (game.gui.hud.isHidden() != hidden) {
			game.gui.hud.toggle();
		}
	}

	/** Runs commands with all permissions. A mistake in one of them ends the test. */
	private void command(String... commands) {
		this.onServer(server -> {
			for (String command : commands) {
				server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSource(new CommandSource() {
					@Override
					public void sendSystemMessage(Component message) {
						Scenes.this.problems.add(command + ": " + message.getString());
					}

					@Override
					public boolean acceptsSuccess() {
						return false;
					}

					@Override
					public boolean acceptsFailure() {
						return true;
					}

					@Override
					public boolean shouldInformAdmins() {
						return false;
					}
				}), command);
			}
		});
		check(this.problems.isEmpty(), String.join("\n", this.problems));
	}

	private void onServer(Consumer<MinecraftServer> action) {
		this.context.runOnClient(game -> {
			MinecraftServer server = game.getSingleplayerServer();
			check(server != null, "a world is open");
			server.execute(() -> action.accept(server));
		});
		this.context.waitTicks(25);
	}

	/** Waits until all chunks have arrived and are drawn. */
	private void waitForWorld() {
		int[] quiet = {0, 0}, ticks = {0};
		this.context.waitFor(game -> {
			ClientChunkCache chunks = game.level.getChunkSource();
			int loaded = chunks.getLoadedChunksCount();
			boolean same = loaded == quiet[1] && game.levelRenderer.hasRenderedAllSections();
			quiet[0] = same ? quiet[0] + 1 : 0;
			quiet[1] = loaded;
			if (++ticks[0] % 500 == 0) {
				PotentClient.LOG.info("Waiting for the world since {} ticks: {} chunks, {}", ticks[0], loaded,
						game.levelRenderer.hasRenderedAllSections() ? "all are drawn" : "not all are drawn");
			}
			return quiet[0] > 100;
		}, 100 * 60);
	}
}
