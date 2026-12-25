package io.github.dpotentt.potentclient.modules;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.InputConstants;
import io.github.dpotentt.potentclient.PotentClient;
import io.github.dpotentt.potentclient.hud.PotentHud;
import io.github.dpotentt.potentclient.ui.draw.Canvas;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.jspecify.annotations.Nullable;

/**
 * The modules that the player has made with the AI in the launcher. The launcher writes those that are switched on into a file next to the
 * one that the game was started with, and the game takes over every change within a second.
 */
public final class Modules {
	private static final int FORMAT = 1;

	private static List<Module> running = List.of();
	/** What each of them was made from, to leave those alone that haven't changed. */
	private static Map<Module, JsonObject> sources = Map.of();
	private static @Nullable Map<String, Setting> settings;
	/** A message of a module isn't one that modules listen to. */
	private static boolean quiet;

	private Modules() {
	}

	static Map<String, Setting> settings() {
		if (settings == null) {
			settings = Setting.all();
		}
		return settings;
	}

	static Setting setting(String name) {
		Setting found = settings().get(name);
		if (found == null) {
			throw new ModuleException("there is no setting " + name);
		}
		return found;
	}

	static List<Module> running() {
		return running;
	}

	public static boolean isEmpty() {
		return running.isEmpty();
	}

	/** @throws JsonParseException if the file can't be understood */
	public static JsonArray parse(String json) {
		try {
			JsonObject file = JsonParser.parseString(json).getAsJsonObject();
			if (file.get("format").getAsInt() != FORMAT) {
				throw new JsonParseException("another format");
			}
			return file.getAsJsonArray("modules");
		} catch (IllegalStateException | NullPointerException | NumberFormatException | UnsupportedOperationException | ClassCastException e) {
			throw new JsonParseException("not a file about modules", e);
		}
	}

	/** Only from the game's own thread. */
	public static void use(JsonArray wanted) {
		List<Module> next = new ArrayList<>();
		Map<Module, JsonObject> from = new HashMap<>();
		for (JsonElement one : wanted) {
			String name = "?";
			try {
				JsonObject entry = one.getAsJsonObject();
				JsonObject file = entry.getAsJsonObject("module");
				name = file.get("name").getAsString();
				Module module = sources.entrySet().stream().filter(before -> before.getValue().equals(entry)).map(Map.Entry::getKey).findFirst()
						.orElseGet(() -> new Module(entry.get("id").getAsString(), file, entry.getAsJsonObject("values")));
				next.add(module);
				from.put(module, entry);
			} catch (RuntimeException e) {
				// Also everything that Gson throws if something is missing.
				PotentClient.LOG.error("The module {} can't be used: {}", name, e.toString());
			}
		}
		if (next.equals(running)) {
			return;
		}
		running.forEach(module -> module.settings().keySet().forEach(name -> setting(name).decide(null)));
		running = List.copyOf(next);
		sources = from;
		List<ModuleItem> hud = running.stream().flatMap(module -> module.hud().stream()).toList();
		PotentHud.layout().replaceModules(hud, item -> PotentClient.id(((ModuleItem) item).id()));
		Looks.use(running);
		PotentClient.LOG.info("Modules: {}", running.isEmpty() ? "none" : String.join(", ", running.stream().map(Module::name).toList()));
	}

	/** Called 20 times a second, also in the menus (see MinecraftMixin). */
	public static void tick(Minecraft game) {
		if (running.isEmpty()) {
			return;
		}
		if (game.player != null && game.level != null) {
			Happenings.tick(game.player);
			running.forEach(Module::tick);
		}
		for (Module module : running) {
			// If it has failed, the options belong to the player again.
			module.settings().forEach((name, value) -> module.element(() -> setting(name).decide(value)));
			if (module.hasFailed()) {
				module.settings().keySet().forEach(name -> setting(name).decide(null));
			}
		}
	}

	/** Called before every picture. */
	public static void frame() {
		if (!running.isEmpty() || Looks.isLeft()) {
			Looks.update();
		}
	}

	/** Called for every picture with a world, after the game has drawn its own HUD. */
	public static void draw(GuiGraphicsExtractor graphics) {
		if (running.isEmpty()) {
			return;
		}
		Canvas canvas = Canvas.of(graphics);
		for (Module module : running) {
			module.draw(canvas, graphics.guiWidth(), graphics.guiHeight());
		}
	}

	static void happened(String event) {
		running.forEach(module -> module.happened(event));
	}

	/** Any key goes down while the player is in the world and no screen is open. It still does what it does in the game. */
	public static void pressed(InputConstants.Key key) {
		if (!running.isEmpty()) {
			running.forEach(module -> module.pressed(key));
		}
	}

	static void quietly(Runnable work) {
		quiet = true;
		try {
			work.run();
		} finally {
			quiet = false;
		}
	}

	static boolean isQuiet() {
		return quiet;
	}
}
