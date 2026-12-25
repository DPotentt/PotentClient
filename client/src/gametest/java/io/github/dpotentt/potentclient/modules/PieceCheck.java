package io.github.dpotentt.potentclient.modules;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;

/** Whether the game really has every piece that the AI is told about, and what it can set. It is in this package to see what is inside. */
public final class PieceCheck {
	private PieceCheck() {
	}

	private static String example(String type) {
		return switch (type) {
			case "number" -> "2";
			case "bool" -> "true";
			case "color" -> "#80FF0000";
			case "any", "text" -> "'stone'";
			case "event" -> "'hit'";
			default -> type.split("\\|")[0];
		};
	}

	private static JsonElement value(String name, String type) {
		if (type.equals("actions") || type.equals("shapes")) {
			return new JsonArray();
		}
		return new JsonPrimitive(switch (name) {
			case "var" -> "word";
			case "icon" -> "heart";
			case "as" -> "n";
			case "sound" -> "'block.note_block.pling'";
			case "particle" -> "'heart'";
			default -> example(type);
		});
	}

	private static JsonObject example(String kind, String id, JsonArray piece, boolean everything) {
		JsonObject made = new JsonObject();
		made.addProperty(kind, id);
		piece.get(0).getAsJsonObject().entrySet().forEach(one -> made.add(one.getKey(), value(one.getKey(), one.getValue().getAsString())));
		if (everything) {
			piece.get(1).getAsJsonObject().entrySet().forEach(one -> made.add(one.getKey(), value(one.getKey(), one.getValue().getAsString())));
		}
		return made;
	}

	private static JsonObject module(String part, JsonElement content) {
		JsonObject vars = new JsonObject();
		vars.addProperty("word", "''");
		JsonObject module = new JsonObject();
		module.addProperty("format", 1);
		module.addProperty("name", "Check");
		module.add("vars", vars);
		module.add(part, content);
		return module;
	}

	/** @return everything that is wrong */
	public static List<String> problems(JsonObject pieces) {
		List<String> problems = new ArrayList<>();
		Module nothing = new Module("check", module("screen", new JsonArray()), new JsonObject());
		pieces.getAsJsonObject("values").entrySet().forEach(one -> attempt(problems, one.getKey(), () -> {
			Node node = Formula.read(one.getKey(), nothing);
			String kind = one.getValue().getAsJsonArray().get(0).getAsString();
			same(node.kind.name().toLowerCase(Locale.ROOT), kind);
			node.text();
		}));
		pieces.getAsJsonObject("functions").entrySet().forEach(one -> attempt(problems, one.getKey() + "()", () -> {
			JsonArray about = one.getValue().getAsJsonArray();
			List<String> with = new ArrayList<>();
			about.get(1).getAsJsonArray().forEach(type -> with.add(switch (one.getKey()) {
				case "key" -> "'w'";
				case "armor_item", "armor_durability" -> "'head'";
				case "effect", "effect_level" -> "'strength'";
				default -> example(type.getAsString());
			}));
			Node node = Formula.read(one.getKey() + "(" + String.join(", ", with) + ")", nothing);
			same(node.kind.name().toLowerCase(Locale.ROOT), about.get(0).getAsString());
			node.text();
		}));
		TreeSet<String> looks = new TreeSet<>();
		pieces.getAsJsonObject("looks").entrySet().forEach(one -> {
			if (one.getKey().endsWith(".*")) {
				for (String part : List.of("color", "size", "amount")) {
					looks.add(one.getKey().replace("*", part));
				}
			} else {
				looks.add(one.getKey());
			}
		});
		attempt(problems, "looks", () -> same(new TreeSet<>(Looks.ids()).toString(), looks.toString()));
		List<String> particles = pieces.getAsJsonArray("particle_names").asList().stream().map(JsonElement::getAsString).toList();
		net.minecraft.core.registries.BuiltInRegistries.PARTICLE_TYPE.keySet().stream().map(net.minecraft.resources.Identifier::getPath)
				.filter(name -> !particles.contains(name)).forEach(name -> problems.add("the AI doesn't know the particle " + name));
		attempt(problems, "a single particle", () -> same(Looks.find("particles.soul_fire_flame.color").kind.name(), "COLOR"));
		pieces.getAsJsonObject("shapes").entrySet().forEach(one -> {
			for (boolean everything : new boolean[] {false, true}) {
				attempt(problems, "shape " + one.getKey(), () -> {
					JsonArray list = new JsonArray();
					list.add(example("shape", one.getKey(), one.getValue().getAsJsonArray(), everything));
					new Module("check", module("screen", list), new JsonObject());
				});
			}
		});
		pieces.getAsJsonObject("actions").entrySet().forEach(one -> {
			for (boolean everything : new boolean[] {false, true}) {
				attempt(problems, "action " + one.getKey(), () -> {
					JsonArray actions = new JsonArray();
					actions.add(example("action", one.getKey(), one.getValue().getAsJsonArray(), everything));
					JsonObject on = new JsonObject();
					on.addProperty("event", "check");
					on.add("do", actions);
					JsonArray list = new JsonArray();
					list.add(on);
					Module module = new Module("check", module("on", list), new JsonObject());
					module.happened("check");
					same(String.valueOf(module.hasFailed()), "false");
				});
			}
		});
		return problems;
	}

	private static void same(String is, String expected) {
		if (!is.equals(expected)) {
			throw new IllegalStateException("is " + is + " instead of " + expected);
		}
	}

	private static void attempt(List<String> problems, String what, Runnable work) {
		try {
			work.run();
		} catch (RuntimeException | LinkageError e) {
			problems.add(what + ": " + e);
		}
	}

	/** Everything of Potent Client's own that modules can decide, and the icons, for the AI and for the server that checks its answers. */
	public static String settings() {
		Gson gson = new GsonBuilder().disableHtmlEscaping().create();
		List<String> lines = new ArrayList<>();
		Modules.settings().forEach((id, setting) -> lines.add("\t\t" + gson.toJson(id) + ": " + gson.toJson(setting.facts)));
		// Those of other companies are only for the buttons that lead there.
		List<String> icons = Arrays.stream(Icon.values()).filter(icon -> icon != Icon.DISCORD && icon != Icon.YOUTUBE)
				.map(icon -> icon.name().toLowerCase(Locale.ROOT)).toList();
		return "{\n\t\"icons\": " + gson.toJson(icons) + ",\n\t\"settings\": {\n" + String.join(",\n", lines) + "\n\t}\n}\n";
	}

	/** @return the colour that a module gives something now */
	public static int look(String id) {
		return Looks.find(id).or(0);
	}

	public static boolean isTidy() {
		return !Looks.isLeft();
	}

	public static List<String> running() {
		return Modules.running().stream().map(module -> module.name() + (module.hasFailed() ? " (failed)" : "")).toList();
	}
}
