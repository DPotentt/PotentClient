//? file >=26.4
package io.github.dpotentt.potentclient.gametest;

import com.google.gson.JsonPrimitive;
import io.github.dpotentt.potentclient.PotentClient;
import io.github.dpotentt.potentclient.features.Waypoint;
import io.github.dpotentt.potentclient.feature.Features;
import io.github.dpotentt.potentclient.feature.Tint;
import io.github.dpotentt.potentclient.game.Friends;
import io.github.dpotentt.potentclient.hud.Anchor;
import io.github.dpotentt.potentclient.hud.PotentHud;
import io.github.dpotentt.potentclient.hud.Spot;
import io.github.dpotentt.potentclient.link.LauncherLink;
import io.github.dpotentt.potentclient.modules.PieceCheck;
import io.github.dpotentt.potentclient.ui.editor.HudEditor;
import io.github.dpotentt.potentclient.ui.friends.FriendsScreen;
import io.github.dpotentt.potentclient.ui.hub.Hub;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;

/** Not a test: takes the pictures of the game for the website (website/pictures). They have nothing in them that belongs to somebody else. */
public final class SitePictures extends GameTest {
	private static final int[] SIZE = {1920, 1080, 3};
	/** A cherry grove in the demo world, looking at the sunset. */
	private static final String PLACE = "-832 122 704";
	private static final String SAM = "22222222222242228222222222222222";
	private static final String KIM = "33333333333343338333333333333333";

	private final Path launch = Path.of(System.getProperty(LauncherLink.PROPERTY));

	@Override
	protected boolean isSpecial() {
		return true;
	}

	@Override
	protected void run() {
		this.steps.size(SIZE);
		try (PretendServices services = new PretendServices()) {
			String before = Files.readString(this.launch);
			this.write(before.replaceFirst("\"accounts\": \\{[^}]*}", services.address()));
			try {
				this.enterWorld();
				this.prepare();
				this.places();
				this.playing();
				this.box();
				this.friends(services.friends);
				this.fight();
				this.particlePages();
			} finally {
				this.write(before);
			}
		} catch (IOException e) {
			throw new AssertionError(e);
		}
		this.context.setScreen(() -> null);
		this.leaveWorld();
	}

	private void write(String text) throws IOException {
		Path unfinished = this.launch.resolveSibling("launch.json.part");
		Files.writeString(unfinished, text);
		Files.move(unfinished, this.launch, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
	}

	private void picture(String name) {
		// The sun would go on.
		Stage.command(this.context, "time set 12420");
		Stage.command(this.context, "fill -834 121 702 -830 121 706 barrier");
		Stage.command(this.context, "tp @a " + PLACE + " 90 4");
		this.context.getInput().setCursorPos(SIZE[0] * 0.985, SIZE[1] * 0.6);
		this.context.waitTicks(12);
		this.context.takeScreenshot("site-" + name);
	}

	private void prepare() {
		this.context.runOnClient(game -> game.options.renderDistance().set(16));
		for (String command : List.of("gamemode survival @a", "time set 12420", "tp @a -832 200 704", "fill -834 121 702 -830 121 706 barrier", "tp @a " + PLACE + " 90 4",
				"kill @e[type=!player]")) {
			Stage.command(this.context, command);
		}
		for (String item : List.of("armor.head with diamond_helmet[damage=60]", "armor.chest with netherite_chestplate[damage=90]", "armor.legs with diamond_leggings[damage=210]",
				"armor.feet with netherite_boots[damage=30]", "hotbar.0 with netherite_sword[damage=300]",
				"hotbar.1 with diamond_pickaxe[damage=400]", "hotbar.2 with golden_apple 12", "hotbar.3 with ender_pearl 16", "hotbar.4 with cherry_planks 64",
				"hotbar.5 with torch 48", "hotbar.8 with water_bucket", "inventory.2 with cherry_log 40",
				"inventory.4 with purple_shulker_box[container=[{slot:0,item:{id:diamond,count:64}},{slot:1,item:{id:diamond,count:37}},{slot:2,item:{id:emerald,count:52}},"
						+ "{slot:4,item:{id:netherite_ingot,count:9}},{slot:9,item:{id:amethyst_shard,count:64}},{slot:10,item:{id:ender_pearl,count:16}},"
						+ "{slot:12,item:{id:elytra}},{slot:13,item:{id:trident}},{slot:18,item:{id:golden_carrot,count:64}},{slot:20,item:{id:experience_bottle,count:64}},"
						+ "{slot:26,item:{id:iron_ingot,count:31}}]]",
				"inventory.7 with golden_carrot 33", "inventory.12 with iron_ingot 24", "inventory.16 with book 5")) {
			Stage.command(this.context, "item replace entity @a " + item);
		}
		Stage.command(this.context, "effect give @a speed 95 1 true");
		Stage.command(this.context, "effect give @a fire_resistance 240 0 true");
		this.context.runOnClient(game -> {
			game.getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);
			game.gui.hud.getChat().clearMessages(true);
			this.element("compass", new Spot(Anchor.TOP, 0, 6, 1, true));
			this.element("armor", new Spot(Anchor.BOTTOM_LEFT, 6, -6, 1, true));
			this.element("keystrokes", new Spot(Anchor.BOTTOM_RIGHT, -6, -6, 1, true));
			this.element("effects", new Spot(Anchor.TOP_RIGHT, -6, 6, 1, true));
			this.element("coordinates", new Spot(Anchor.TOP_LEFT, 6, 6, 1, true));
			// What it says here depends on the hidden window of the tests, so it would only mislead.
			this.element("fps", new Spot(Anchor.TOP_LEFT, 6, 6, 1, false));
		});
		this.context.waitTicks(300);
		this.context.runOnClient(game -> game.gui.hud.getChat().clearMessages(true));
	}

	private void element(String id, Spot spot) {
		PotentHud.layout().find(PotentClient.id(id)).spot(spot);
	}

	private void waypoint(String name, String symbol, int color, int x, int y, int z) {
		Waypoint place = Features.WAYPOINTS.add();
		place.name = name;
		place.symbol = symbol;
		place.color = color;
		place.x = x;
		place.y = y;
		place.z = z;
	}

	private void places() {
		this.context.runOnClient(game -> {
			this.waypoint("Home", "\uD83C\uDFE0", 0xFFC084FC, -960, 140, 712);
			this.waypoint("Diamonds", "\u26CF", 0xFF67E8F9, -1010, 140, 606);
			this.waypoint("Sam's base", "", 0xFFFDE68A, -900, 132, 750);
			Features.WAYPOINTS.options().stream().filter(option -> option.key().equals("waypoint_label")).forEach(option -> option.read(new JsonPrimitive("always")));
		});
	}

	private void playing() {
		this.picture("playing");
		Stage.command(this.context, "tp @a " + PLACE + " 90 4");
		this.context.setScreen(() -> new HudEditor(null));
		this.context.waitTicks(20);
		this.picture("editor");
		for (Hub.Place place : List.of(Hub.Place.ALL, Hub.Place.WORLD, Hub.Place.VIDEO)) {
			this.context.setScreen(() -> new Hub(null, place));
			this.context.waitTicks(10);
			this.picture("menu-" + place.name().toLowerCase(java.util.Locale.ROOT));
		}
		this.context.setScreen(() -> null);
	}

	private void box() {
		this.context.setScreen(() -> new InventoryScreen(Minecraft.getInstance().player));
		this.context.waitTicks(5);
		Stage.command(this.context, "time set 12420");
		// The first slot of the inventory is at 8, 84 in a picture of 176 x 166.
		this.context.getInput().setCursorPos(SIZE[0] / 2.0 + (-88 + 16 + 4 * 18) * SIZE[2], SIZE[1] / 2.0 + 9.0 * SIZE[2]);
		this.context.waitTicks(10);
		this.context.takeScreenshot("site-box");
		this.context.setScreen(() -> null);
	}

	private void friends(PretendFriends friends) {
		friends.state("online", null);
		friends.person(SAM, "Sam", "friend", "26.4.1");
		friends.person(KIM, "Kim", "friend", "");
		friends.person("55555555555545558555555555555555", "Robin", "friend", null);
		friends.person("66666666666646668666666666666666", "Noor", "asking", null);
		for (Map.Entry<Boolean, String> line : List.<Map.Entry<Boolean, String>>of(Map.entry(false, "found a cherry grove right next to a village"), Map.entry(true, "no way, where?"),
				Map.entry(false, "-832, 704. bring saplings"), Map.entry(true, "omw, let me grab my elytra"), Map.entry(false, "sunset looks unreal from here"))) {
			friends.message(SAM, line.getKey(), line.getValue(), true);
		}
		this.context.waitFor(game -> Friends.get().list() != null && Friends.get().missing() == null, 400);
		this.context.setScreen(() -> new FriendsScreen(null));
		this.context.waitTicks(20);
		this.steps.clickRow("Sam");
		this.context.waitFor(game -> Friends.get().chat() != null, 400);
		this.context.waitTicks(10);
		this.picture("friends");
	}

	/** One and the same hit with different particles, and then with a module. */
	private void fight() {
		this.context.setScreen(() -> null);
		for (String command : List.of("kill @e[type=!player]", "tp @a -846 123 712 90 6",
				"fill -855 123 709 -845 128 715 air", "fill -855 122 709 -845 122 715 grass_block",
				"summon husk -849 123 712.2 {NoAI:1b,Silent:1b,PersistenceRequired:1b,Health:1000f,attributes:[{id:\"max_health\",base:1000d}],"
						+ "Rotation:[-100f,0f],equipment:{head:{id:diamond_helmet},chest:{id:netherite_chestplate},legs:{id:diamond_leggings},feet:{id:netherite_boots}}}",
				"effect clear @a")) {
			Stage.command(this.context, command);
		}
		this.context.runOnClient(game -> {
			Features.WAYPOINTS.turn(false);
			for (String id : List.of("compass", "coordinates", "keystrokes")) {
				PotentHud.layout().find(PotentClient.id(id)).spot(new Spot(Anchor.TOP_LEFT, 6, 6, 1, false));
			}
			Features.PARTICLES.reset();
			Features.PARTICLES.turn(true);
		});
		this.context.waitTicks(100);
		this.hit("own", 3);
		this.particles(0xFFFF4FB8, 1.4f, 2);
		this.hit("pink", 3);
		this.particles(0xFF35D6FF, 1.4f, 2);
		this.hit("blue", 3);
		this.particles(0xFFFFC21A, 1.4f, 2);
		this.hit("gold", 3);
		this.context.runOnClient(game -> Features.PARTICLES.one("crit").kind.choice.shown.set(false));
		this.context.runOnClient(game -> Features.PARTICLES.changed());
		this.hit("none", 3);
		this.context.runOnClient(game -> {
			Features.PARTICLES.reset();
			Features.PARTICLES.changed();
		});
		this.module(MODULE);
		this.context.waitFor(game -> PieceCheck.running().equals(List.of("Green crits")), 400);
		this.context.waitTicks(40);
		this.hit("module", 5);
		this.module("");
		this.context.waitTicks(40);
	}

	/** Made by hand, from the same pieces that the AI has. */
	private static final String MODULE = """
			{"format":1,"name":"Green crits","about":"Critical hits are green, and a counter shows the combo.","options":[],
			"looks":{"particles.crit.color":"#4ADE80","particles.crit.size":"1.4"},
			"hud":[{"name":"Combo","width":"84","height":"34","at":"center","x":"-104","y":"-30","if":"combo > 1","draw":[
			{"shape":"text","text":"'' + combo","x":"42","y":"0","size":"2.5","align":"center","color":"#4ADE80"},
			{"shape":"text","text":"'COMBO'","x":"42","y":"24","align":"center","color":"#FFFFFF"}]}]}""";

	private void module(String module) {
		String entry = module.isEmpty() ? "" : "{\"id\":\"m1\",\"values\":{},\"module\":" + module + "}";
		try {
			Files.writeString(this.launch.resolveSibling("modules.json"), "{\"format\":1,\"modules\":[" + entry + "]}");
		} catch (IOException e) {
			throw new AssertionError(e);
		}
	}

	private void particles(int color, float size, float amount) {
		this.context.runOnClient(game -> {
			var hits = Features.PARTICLES.one("crit").kind.choice;
			hits.colored.set(true);
			hits.color.set(new Tint(color, false));
			hits.size.set(size);
			hits.amount.set(amount);
			Features.PARTICLES.changed();
		});
	}

	private void hit(String name, int times) {
		for (int i = 0; i < times; i++) {
			this.context.runOnClient(game -> {
				for (var entity : game.level.entitiesForRendering()) {
					if (entity instanceof net.minecraft.world.entity.monster.zombie.Husk) {
						game.gameMode.attack(game.player, entity);
					}
				}
			});
			this.context.waitTicks(14);
		}
		// Others come out in the evening, and would join in.
		Stage.command(this.context, "kill @e[type=!player,type=!husk]");
		Stage.command(this.context, "tp @a -846 123 712 90 6");
		Stage.command(this.context, "time set 11850");
		this.context.waitTicks(12);
		this.context.runOnClient(game -> {
			game.gui.hud.getChat().clearMessages(true);
			game.particleEngine.clearParticles();
			for (var entity : game.level.entitiesForRendering()) {
				if (entity instanceof net.minecraft.world.entity.monster.zombie.Husk) {
					game.particleEngine.createTrackingEmitter(entity, net.minecraft.core.particles.ParticleTypes.CRIT);
				}
			}
		});
		this.context.waitTicks(5);
		this.context.takeScreenshot("site-fight-" + name);
		this.context.waitTicks(30);
	}

	private void particlePages() {
		this.particles(0xFFFF4FB8, 1.4f, 2);
		this.context.runOnClient(game -> Features.PARTICLES.one("enchanted_hit").choice.shown.set(false));
		this.context.setScreen(() -> new Hub(null, Hub.Place.VIDEO));
		this.context.waitTicks(5);
		this.steps.reach("Customise particles");
		this.steps.clickRow("Customise particles");
		this.context.waitTicks(8);
		this.context.takeScreenshot("site-particles-all");
		this.steps.clickRow("Hits", 100, com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT);
		this.context.waitTicks(8);
		this.context.takeScreenshot("site-particles-group");
		this.context.setScreen(() -> null);
		this.context.runOnClient(game -> {
			Features.PARTICLES.reset();
			Features.PARTICLES.changed();
			PotentClient.LOG.info("features: {}, elements: {}", Features.all().size() - 1, PotentHud.layout().items().size());
		});
	}
}
