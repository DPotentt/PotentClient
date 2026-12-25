package io.github.dpotentt.potentclient.modules;

import io.github.dpotentt.potentclient.feature.Feature;
import io.github.dpotentt.potentclient.feature.Features;
import io.github.dpotentt.potentclient.feature.Option;
import io.github.dpotentt.potentclient.feature.Tint;
import io.github.dpotentt.potentclient.hud.HudItem;
import io.github.dpotentt.potentclient.hud.PotentHud;
import io.github.dpotentt.potentclient.modules.Node.Kind;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;

/**
 * An option of Potent Client that a module decides for a while. What the player has chosen stays as it is, and counts again when the
 * module is off.
 */
final class Setting {
	/** These play for the player, or let them see what they otherwise couldn't. Nobody but the player decides about them. */
	static final Set<String> ONLY_THE_PLAYER = Set.of("sprint", "sneak", "walk", "free_look", "waypoints", "copy_place");

	final Kind kind;
	/** What the AI and our server know about it. */
	final Map<String, Object> facts;
	private final Consumer<@Nullable Node> decide;

	private Setting(Kind kind, Map<String, Object> facts, Consumer<@Nullable Node> decide) {
		this.kind = kind;
		this.facts = facts;
		this.decide = decide;
	}

	/** @param value nothing gives the option back to the player */
	void decide(@Nullable Node value) {
		this.decide.accept(value);
	}

	/** Everything that a module can decide, by its name such as {@code crosshair.color} or {@code hud.fps.on}. */
	static Map<String, Setting> all() {
		Map<String, Setting> all = new LinkedHashMap<>();
		for (Feature feature : Features.all()) {
			if (ONLY_THE_PLAYER.contains(feature.id())) {
				continue;
			}
			all.put(feature.id() + ".on", new Setting(Kind.BOOL, facts("switch", feature.name().getString() + ": " + feature.explanation().getString()),
					value -> feature.decide(value == null ? null : value.on())));
			for (Option<?> option : feature.options()) {
				Setting made = of(option, feature::changed);
				all.put(feature.id() + "." + option.key(), made);
			}
		}
		for (HudItem item : PotentHud.layout().items()) {
			if (!item.isOwn()) {
				continue;
			}
			String id = "hud." + item.id().getPath();
			all.put(id + ".on", new Setting(Kind.BOOL, facts("switch", "HUD: " + item.element().name().getString()),
					value -> item.decide(value == null ? null : value.on())));
			for (Option<?> option : item.element().options()) {
				all.put(id + "." + option.key(), of(option, () -> {
				}));
			}
		}
		return all;
	}

	private static Map<String, Object> facts(String type, String name) {
		Map<String, Object> facts = new LinkedHashMap<>();
		facts.put("type", type);
		facts.put("name", name);
		return facts;
	}

	private static Setting of(Option<?> option, Runnable changed) {
		String name = option.name().getString();
		return switch (option) {
			case Option.Switch one -> new Setting(Kind.BOOL, facts("switch", name), value -> decide(one, value == null ? null : value.on(), changed));
			case Option.Range one -> {
				Map<String, Object> facts = facts("number", name);
				facts.put("from", one.from());
				facts.put("to", one.to());
				yield new Setting(Kind.NUMBER, facts, value -> decide(one, value == null ? null : Math.clamp(value.real(), one.from(), one.to()), changed));
			}
			case Option.Color one -> new Setting(Kind.COLOR, facts("color", name), value -> decide(one, value == null ? null : new Tint(value.color(), false), changed));
			case Option.Choice<?> one -> choice(one, name, changed);
		};
	}

	private static <E extends Enum<E>> Setting choice(Option.Choice<E> option, String name, Runnable changed) {
		Map<String, Object> facts = facts("choice", name);
		facts.put("choices", option.values().stream().map(one -> one.name().toLowerCase(Locale.ROOT)).toList());
		return new Setting(Kind.TEXT, facts, value -> {
			String wanted = value == null ? "" : value.text();
			decide(option, option.values().stream().filter(one -> one.name().equalsIgnoreCase(wanted)).findFirst().orElse(null), changed);
		});
	}

	private static <T> void decide(Option<T> option, @Nullable T value, Runnable changed) {
		if (option.decide(value)) {
			changed.run();
		}
	}
}
