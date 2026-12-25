package io.github.dpotentt.potentclient.modules;

import io.github.dpotentt.potentclient.modules.Node.Kind;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;

/** How modules want one kind of particles to look. They can say it about a single one, about a group, and about all. */
public final class ParticleLook {
	private record Three(Look color, Look size, Look amount) {
		Three(String name) {
			this(new Look("particles." + name + ".color", Kind.COLOR), new Look("particles." + name + ".size", Kind.NUMBER),
					new Look("particles." + name + ".amount", Kind.NUMBER));
		}

		private void addTo(Map<String, Look> all) {
			for (Look look : List.of(this.color, this.size, this.amount)) {
				all.put(look.id, look);
			}
		}
	}

	private static final String ALL = "all";
	/** The names are those of the game, and "breaking" and "mining" are the pieces of blocks (see features/Particles). */
	private static final Map<String, List<String>> GROUPS = new LinkedHashMap<>();
	private static final Map<String, Three> KNOWN = new HashMap<>();
	private static final Map<String, ParticleLook> LOOKS = new HashMap<>();
	private static boolean any;

	static {
		GROUPS.put(ALL, List.of());
		GROUPS.put("crit", List.of("crit"));
		GROUPS.put("sharpness", List.of("enchanted_hit"));
		GROUPS.put("damage", List.of("damage_indicator"));
		GROUPS.put("sweep", List.of("sweep_attack"));
		GROUPS.put("totem", List.of("totem_of_undying"));
		GROUPS.put("potion", List.of("effect", "instant_effect", "entity_effect", "witch", "raid_omen", "trial_omen", "infested"));
		GROUPS.put("blocks", List.of("breaking", "mining", "block", "block_crumble", "dust_pillar", "dust_plume"));
		GROUPS.put("explosion", List.of("explosion", "explosion_emitter", "poof", "gust", "small_gust", "sonic_boom"));
		GROUPS.put("fire", List.of("flame", "small_flame", "soul_fire_flame", "copper_fire_flame", "lava", "soul"));
		GROUPS.put("smoke", List.of("smoke", "large_smoke", "white_smoke", "campfire_cosy_smoke", "campfire_signal_smoke"));
		GROUPS.put("water", List.of("splash", "bubble", "bubble_pop", "bubble_column_up", "underwater", "current_down", "fishing", "rain", "dripping_water",
				"falling_water"));
		GROUPS.put("portal", List.of("portal", "reverse_portal"));
		GROUPS.put("enchanting", List.of("enchant"));
		GROUPS.put("heart", List.of("heart"));
		GROUPS.put("redstone", List.of("dust", "dust_color_transition", "electric_spark"));
		GROUPS.put("firework", List.of("firework", "flash"));
		GROUPS.put("leaves", List.of("cherry_leaves", "pale_oak_leaves", "tinted_leaves", "falling_spore_blossom"));
	}

	/** Where to look for what a module says, beginning with what is only about this one. */
	private final List<Three> from = new ArrayList<>();

	private ParticleLook(String name) {
		// A group can be called like one of its members, and then the group is what a module means.
		if (!GROUPS.containsKey(name)) {
			this.from.add(three(name));
		}
		GROUPS.forEach((group, names) -> {
			if (names.contains(name)) {
				this.from.add(three(group));
			}
		});
		this.from.add(three(ALL));
	}

	private static Three three(String name) {
		return KNOWN.computeIfAbsent(name, Three::new);
	}

	/** Those that are in the list for the AI. The single ones aren't, because there are so many. */
	static void addGroups(Map<String, Look> all) {
		GROUPS.keySet().forEach(group -> three(group).addTo(all));
	}

	/** @param id such as {@code particles.soul_fire_flame.color} */
	static @Nullable Look single(String id) {
		String[] parts = id.split("\\.");
		if (parts.length != 3 || !parts[0].equals("particles") || !List.of("color", "size", "amount").contains(parts[2])) {
			return null;
		}
		Three three = three(parts[1]);
		return parts[2].equals("color") ? three.color : parts[2].equals("size") ? three.size : three.amount;
	}

	/** All of single ones that anybody has asked for. */
	static List<Look> singles() {
		return KNOWN.entrySet().stream().filter(one -> !GROUPS.containsKey(one.getKey())).map(Map.Entry::getValue)
				.flatMap(three -> List.of(three.color, three.size, three.amount).stream()).toList();
	}

	static void found(boolean any) {
		ParticleLook.any = any;
	}

	/** Whether modules change any particles at the moment. */
	public static boolean any() {
		return any;
	}

	/** @param name as in the game, without the {@code minecraft:} */
	public static ParticleLook of(String name) {
		return LOOKS.computeIfAbsent(name, ParticleLook::new);
	}

	private @Nullable Look first(Function<Three, Look> part) {
		for (Three three : this.from) {
			Look look = part.apply(three);
			if (look.on()) {
				return look;
			}
		}
		return null;
	}

	/** @return 0 if no module says anything about it */
	public int color() {
		Look look = this.first(Three::color);
		// One that can't be seen at all is a colour as well, but it must not be mistaken for none.
		return look == null ? 0 : look.color() == 0 ? 1 : look.color();
	}

	public float size() {
		Look look = this.first(Three::size);
		return look == null ? 1 : Math.clamp(look.number(), 0, 10);
	}

	public float amount() {
		Look look = this.first(Three::amount);
		return look == null ? 1 : Math.clamp(look.number(), 0, 5);
	}
}
