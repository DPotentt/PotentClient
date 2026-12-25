package io.github.dpotentt.potentclient.gametest;

import static io.github.dpotentt.potentclient.gametest.Steps.check;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.dpotentt.potentclient.feature.Features;
import io.github.dpotentt.potentclient.hud.Backgrounds;
import io.github.dpotentt.potentclient.PotentClient;
import io.github.dpotentt.potentclient.hud.HudItem;
import io.github.dpotentt.potentclient.hud.PotentHud;
import io.github.dpotentt.potentclient.link.LauncherLink;
import io.github.dpotentt.potentclient.modules.PieceCheck;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;

/** The modules that players make with the AI: whether every piece is there, and whether the game shows what they say. */
public final class ModulesTest extends GameTest {
	private static final int[] SIZE = {1280, 720, 3};

	/** Changes a bit of everything that can be seen. */
	private static final String LOOKS = """
			{"format": 1, "name": "Colours", "about": "",
			"options": [{"id": "main", "name": "Colour", "type": "color", "start": "#22D3EE"}],
			"looks": {"particles.crit.color": "main", "particles.crit.size": "3", "world.sky": "#FF5FA2", "world.fog": "#FFB0D0", "world.clouds": "#C0FFE066",
				"world.grass": "#7C5CFF", "world.leaves": "#FF9EC7", "world.water": "#00FFAA", "world.glint": "main", "gui.hearts": "main", "gui.food": "#FFD400",
				"gui.xp_bar": "rainbow(3)", "gui.xp_number": "main", "gui.hotbar": "#FF88FF", "gui.hotbar_selection": "main", "gui.crosshair": "#FF0000",
				"gui.inventory": "#8888FF", "gui.inventory_title": "#FFFFFF", "gui.tooltip": "#E0102030", "gui.tooltip_line": "main", "gui.buttons": "#66FFCC",
				"menu.accent": "#22C55E", "menu.background": "#04140A", "menu.text": "#D9FFE6"},
			"settings": {"crosshair.on": "true"}}""";

	private static final String THINGS = """
			{"format": 1, "name": "Things", "about": "", "vars": {"n": "0"},
			"settings": {"hud.fps.on": "true", "hud.fps.text_color": "#00FF00", "hud.fps.corners": "'square'"},
			"hud": [{"name": "Shapes", "width": "150", "height": "90", "at": "top_right", "x": "-6", "y": "6", "draw": [
				{"shape": "box", "x": "0", "y": "0", "w": "150", "h": "90", "color": "#C0101828", "color2": "#C0402060", "way": "right", "radius": "6", "line": "#FFFFFF"},
				{"shape": "text", "text": "'Health ' + health", "x": "6", "y": "10", "color": "health > 10 ? #55FF55 : #FF5555"},
				{"shape": "text", "text": "'Smooth ' + n", "x": "144", "y": "10", "align": "right", "font": "smooth"},
				{"shape": "bar", "x": "6", "y": "20", "w": "138", "h": "6", "value": "health / max_health", "color": "#FF5555", "radius": "3"},
				{"shape": "circle", "x": "20", "y": "44", "radius": "10", "color": "#FACC15"},
				{"shape": "circle", "x": "46", "y": "44", "radius": "10", "color": "#38BDF8", "thickness": "3"},
				{"shape": "line", "x1": "64", "y1": "54", "x2": "84", "y2": "34", "color": "#FFFFFF", "thickness": "2"},
				{"shape": "icon", "icon": "heart", "x": "98", "y": "44", "color": "#FF77AA", "size": "18"},
				{"shape": "item", "item": "'diamond_sword'", "x": "110", "y": "36"},
				{"shape": "face", "x": "130", "y": "36", "size": "14"},
				{"shape": "graph", "x": "6", "y": "62", "w": "60", "h": "22", "value": "fps", "highest": "200", "color": "#A855F7"},
				{"shape": "repeat", "times": "8", "as": "i", "draw": [{"shape": "box", "x": "72 + i * 9", "y": "66", "w": "7", "h": "14", "color": "hsv(i * 45, 1, 1)"}]}]}],
			"screen": [{"shape": "edges", "color": "#A0FF0000", "width": "30", "if": "health < 10"}],
			"on": [{"event": "when", "if": "health < 10", "do": [
				{"action": "set", "var": "n", "to": "n + 1"},
				{"action": "show", "text": "'Careful'", "place": "title", "color": "#FF8800"},
				{"action": "wait", "seconds": "0.2"},
				{"action": "set", "var": "n", "to": "n + 10"}]},
				{"event": "hurt", "do": [{"action": "sound", "sound": "'block.note_block.pling'"}, {"action": "set", "var": "n", "to": "n + 100"}]}]}""";

	@Override
	protected void run() {
		this.steps.size(SIZE);
		check(this.context.computeOnClient(game -> PieceCheck.running()).isEmpty(), "there are no modules at first");
		this.enterWorld();
		this.context.waitFor(game -> game.player.onGround(), 200);
		this.everyPieceIsThere();
		this.changesLooks();
		this.showsThings();
		this.takesWhatTheLauncherWrites();
		this.goesAway();
		this.leaveWorld();
	}

	private static JsonObject entry(String id, String module, String values) {
		JsonObject entry = new JsonObject();
		entry.addProperty("id", id);
		entry.add("values", JsonParser.parseString(values));
		entry.add("module", JsonParser.parseString(module));
		return entry;
	}

	/** As the launcher does it. */
	private void use(List<String> names, JsonObject... entries) {
		JsonArray modules = new JsonArray();
		for (JsonObject entry : entries) {
			modules.add(entry);
		}
		JsonObject file = new JsonObject();
		file.addProperty("format", 1);
		file.add("modules", modules);
		write("modules.json", file.toString());
		this.context.waitFor(game -> PieceCheck.running().equals(names), 200);
	}

	private static void write(String name, String text) {
		try {
			Files.writeString(Path.of(System.getProperty(LauncherLink.PROPERTY)).resolveSibling(name), text);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	private void everyPieceIsThere() {
		try (var in = new InputStreamReader(ModulesTest.class.getResourceAsStream("/pieces.json"), StandardCharsets.UTF_8)) {
			JsonObject pieces = JsonParser.parseReader(in).getAsJsonObject();
			List<String> problems = this.context.computeOnClient(game -> PieceCheck.problems(pieces));
			check(problems.isEmpty(), "every piece works: " + String.join("; ", problems));
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		// If this fails, the file that the test has written belongs to shared/src/modules/settings.json.
		String settings = this.context.computeOnClient(game -> PieceCheck.settings());
		write("module-settings.json", settings);
		try (var in = ModulesTest.class.getResourceAsStream("/settings.json")) {
			check(in != null && new String(in.readAllBytes(), StandardCharsets.UTF_8).equals(settings), "the AI knows all settings as they are now");
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	private void changesLooks() {
		Stage.command(this.context, "time set noon");
		Stage.command(this.context, "gamemode survival @a");
		Stage.command(this.context, "give @a diamond_sword[enchantments={sharpness:5}]");
		Stage.command(this.context, "experience add @a 30 levels");
		Stage.command(this.context, "execute at @p run setblock ~3 ~-1 ~2 water");
		Stage.command(this.context, "execute at @p run setblock ~-3 ~1 ~3 oak_leaves");
		this.use(List.of("Colours"), entry("a", LOOKS, "{}"));
		this.context.runOnClient(game -> game.particleEngine.createTrackingEmitter(game.player, net.minecraft.core.particles.ParticleTypes.CRIT));
		// Chunks are made new for the colours of plants.
		this.context.waitTicks(80);
		this.context.runOnClient(game -> {
			game.player.setXRot(10);
			for (int i = 0; i < 30; i++) {
				var to = game.player.getEyePosition().add(game.player.getLookAngle().scale(2));
				game.particleEngine.createParticle(net.minecraft.core.particles.ParticleTypes.CRIT, to.x + i * 0.05 - 0.75, to.y, to.z, 0, 0.1, 0);
			}
		});
		this.context.waitTicks(3);
		this.steps.screenshot("module-looks", SIZE);
		this.context.setScreen(() -> new InventoryScreen(net.minecraft.client.Minecraft.getInstance().player));
		this.context.waitTicks(10);
		this.steps.screenshot("module-inventory", SIZE);
		this.context.setScreen(() -> null);
		this.openWindow();
		this.context.waitTicks(20);
		this.steps.screenshot("module-menu", SIZE);
		this.context.setScreen(() -> null);
		this.use(List.of("Colours"), entry("a", LOOKS, "{\"main\": \"#FACC15\"}"));
		this.context.waitFor(game -> PieceCheck.look("gui.hearts") == 0xFFFACC15, 400);
		this.context.waitTicks(3);
		this.steps.screenshot("module-looks-option", SIZE);
	}

	private void showsThings() {
		HudItem fps = PotentHud.layout().find(PotentClient.id("fps"));
		boolean before = fps.spot().visible();
		this.context.runOnClient(game -> fps.spot(fps.spot().shown(false)));
		this.use(List.of("Things"), entry("b", THINGS, "{}"));
		this.context.waitTicks(5);
		check(this.context.computeOnClient(game -> fps.isShown() && !fps.spot().visible()), "a module shows an element, and the player's choice stays");
		this.context.waitTicks(20);
		this.steps.screenshot("module-things", SIZE);
		Stage.command(this.context, "damage @p 12");
		this.context.waitTicks(12);
		this.steps.screenshot("module-hurt", SIZE);
		check(PieceCheck.running().equals(List.of("Things")), "nothing has failed");
		HudItem own = PotentHud.layout().items().stream().filter(item -> item.id().getPath().equals("module/b/0")).findFirst().orElseThrow();
		check(own.element().name().getString().equals("Shapes"), "the module has an element of its own");
		this.context.runOnClient(game -> fps.spot(fps.spot().shown(before)));
	}

	/** A file that a real launcher has written, with a player's choices. */
	private void takesWhatTheLauncherWrites() {
		try (var in = ModulesTest.class.getResourceAsStream("/example.json")) {
			write("modules.json", new String(in.readAllBytes(), StandardCharsets.UTF_8));
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		this.context.waitFor(game -> PieceCheck.running().equals(List.of("Bright crits")), 200);
		this.context.waitFor(game -> PieceCheck.look("particles.crit.color") == 0xFFFFEE00, 400);
		this.context.waitTicks(20);
		check(PieceCheck.running().equals(List.of("Bright crits")), "what the launcher writes runs");
	}

	/** The colour of grass where the player stands, as chunks get it. */
	private int grass() {
		return this.context.computeOnClient(game -> game.level.getBlockTint(game.player.blockPosition(), net.minecraft.client.renderer.BiomeColors.GRASS_COLOR_RESOLVER));
	}

	/** Ticks can be much shorter here than while playing, and some things take real time. */
	private void waitSeconds(double seconds) {
		long until = System.currentTimeMillis() + (long) (seconds * 1000);
		this.context.waitFor(game -> System.currentTimeMillis() > until, 100000);
	}

	private void goesAway() {
		this.use(List.of());
		check(this.grass() != 0xFF7C5CFF, "grass has its own colour again");
		check(PotentHud.layout().items().stream().noneMatch(item -> item.id().getPath().startsWith("module/")), "its element is gone");
		check(this.context.computeOnClient(game -> PotentHud.layout().items().stream().noneMatch(HudItem::isDecided)
				&& Features.all().stream().noneMatch(feature -> feature.isDecided())), "everything belongs to the player again");
		// The same file with something wrong in it does no harm.
		this.use(List.of("Colours"), entry("a", LOOKS, "{}"), entry("c", "{\"format\": 1, \"name\": \"Broken\", \"screen\": [{\"shape\": \"box\"}]}", "{}"));
		this.use(List.of());
		this.context.runOnClient(game -> {
			PotentClient.settings().hudBackgrounds = Backgrounds.SQUARE;
			PotentHud.layout().items().forEach(item -> item.spot(item.spot().shown(true)));
		});
		this.context.waitFor(game -> PieceCheck.isTidy(), 100000);
		this.waitSeconds(4);
		this.steps.screenshot("square-corners", SIZE);
		this.context.runOnClient(game -> {
			PotentClient.settings().hudBackgrounds = Backgrounds.ROUNDED;
			PotentHud.layout().items().forEach(HudItem::reset);
		});
	}
}
