package io.github.dpotentt.potentclient.features;

import com.google.gson.JsonPrimitive;
import io.github.dpotentt.potentclient.feature.Feature;
import io.github.dpotentt.potentclient.feature.Option;
import io.github.dpotentt.potentclient.feature.Options;
import io.github.dpotentt.potentclient.ui.Texts;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * Which particles there are, how many, how large and in which colour. All of that can be said about all particles, about a group of
 * them and about each single one: they are shown if nothing of that is off, amounts and sizes are multiplied, and the colour that was
 * chosen for the fewest counts.
 */
public final class Particles extends Feature {
	/** What the game has no name for: the pieces of a block that is broken, and of one that is being mined. */
	public static final String BREAKING = "breaking";
	public static final String MINING = "mining";

	/** Some particles that belong together. */
	public final class Kind {
		private final String key;
		private final List<String> names;
		public final ParticleChoice choice;
		private final Options options;

		private Kind(String key, String... names) {
			this.key = key;
			this.names = List.of(names);
			this.options = new Options("group." + key + "/");
			this.choice = ParticleChoice.of(Particles.this.options.onOff("particles_" + key, true), this.options);
		}

		/** @param name with a star at the end, all that begin like that are meant */
		private boolean has(String name) {
			return this.names.stream().anyMatch(own -> own.endsWith("*") ? name.startsWith(own.substring(0, own.length() - 1)) : own.equals(name));
		}

		public Component name() {
			return Texts.of("option.particles_" + this.key);
		}

		/** Whether anything but its switch is different than at first. */
		public boolean isLookChanged() {
			return this.options.all().stream().anyMatch(Option::isChanged);
		}

		/** Those that this version of the game has, in the order of the list above. */
		public List<One> members() {
			List<One> found = new ArrayList<>();
			if (this == Particles.this.breaking) {
				this.names.forEach(name -> found.add(one(name)));
				return found;
			}
			BuiltInRegistries.PARTICLE_TYPE.keySet().stream().map(Particles::name).sorted().map(Particles.this::one).filter(one -> one.kind == this).forEach(found::add);
			return found;
		}
	}

	/** A single one, by its name in the game. */
	public final class One {
		private final String name;
		public final Kind kind;
		public final ParticleChoice choice;
		private final Options options;

		private One(String name) {
			this.name = name;
			this.kind = Particles.this.kinds.stream().filter(kind -> kind.has(name)).findFirst().orElse(Particles.this.others);
			this.options = new Options(name + "/");
			this.choice = ParticleChoice.of(this.options.onOff("shown", true), this.options);
		}

		/** As the game calls it, without the {@code minecraft:} in front of it. */
		public String id() {
			return this.name;
		}

		public Component name() {
			String key = "particle." + this.name;
			return Texts.exists(key) ? Texts.of(key) : Component.literal(readable(this.name));
		}

		/** Whether there is only one of it at a time. More of them would be at the same place, and fewer would only leave gaps. */
		public boolean isSingle() {
			return SINGLE.contains(this.name);
		}

		/** Whether it can't be seen itself, but only makes others. */
		public boolean isSource() {
			return SOURCES.contains(this.name);
		}

		/** Whether it, its group and everything are switched on. */
		public boolean isShown() {
			return this.choice.isShown() && this.kind.choice.isShown();
		}

		/** @return how many there should be instead of one */
		public float amount() {
			if (!this.isShown()) {
				return 0;
			}
			float amount = this.choice.amount.get() * this.kind.choice.amount.get() * Particles.this.all.amount.get();
			return amount > 0 && this.isSingle() ? 1 : amount;
		}

		public float size() {
			return this.choice.size.get() * this.kind.choice.size.get() * Particles.this.all.size.get();
		}

		/** @return 0 if it keeps its own */
		public int color() {
			for (ParticleChoice from : List.of(this.choice, this.kind.choice, Particles.this.all)) {
				if (from.colored.on()) {
					return from.color.now() | 0xFF000000;
				}
			}
			return 0;
		}

		public boolean isChanged() {
			return this.options.all().stream().anyMatch(Option::isChanged);
		}

		public void reset() {
			this.options.all().forEach(Option::reset);
			Particles.this.changed();
		}
	}

	private static final Set<String> SINGLE = Set.of("explosion_emitter", "sweep_attack", "elder_guardian", "sonic_boom", "flash", "vibration", "gust_emitter_large",
			"gust_emitter_small", "block_marker", "geyser", "noxious_gas_cloud");
	private static final Set<String> SOURCES = Set.of("explosion_emitter", "elder_guardian", "gust_emitter_large", "gust_emitter_small", "geyser", "noxious_gas_cloud");

	public final ParticleChoice all = ParticleChoice.ofAll(this.options);
	private final Kind breaking = new Kind("breaking", BREAKING, MINING);
	/** Those of mods, and what a later version of the game adds. */
	private final Kind others = new Kind("others");
	private final List<Kind> kinds = List.of(
			this.breaking,
			new Kind("steps", "block", "block_crumble", "dust_pillar", "dust_plume"),
			new Kind("hits", "crit", "enchanted_hit", "damage_indicator", "sweep_attack"),
			new Kind("potions", "effect", "instant_effect", "entity_effect", "witch", "raid_omen", "trial_omen", "infested"),
			new Kind("explosions", "explosion", "explosion_emitter", "poof", "gust*", "small_gust", "sonic_boom", "flash"),
			new Kind("fireworks", "firework"),
			new Kind("totems", "totem_of_undying"),
			new Kind("smoke", "smoke", "large_smoke", "white_smoke", "campfire_*", "cloud"),
			new Kind("fire", "flame", "small_flame", "soul_fire_flame", "copper_fire_flame", "lava", "soul"),
			new Kind("rain", "rain"),
			new Kind("water", "splash", "bubble*", "underwater", "current_down", "fishing", "dolphin", "nautilus"),
			new Kind("drops", "dripping_*", "falling_*", "landing_*"),
			new Kind("magic", "enchant", "portal", "reverse_portal", "end_rod", "dragon_breath"),
			new Kind("redstone", "dust", "dust_color_transition", "electric_spark", "vibration"),
			new Kind("moods", "heart", "angry_villager", "happy_villager", "composter", "note"),
			new Kind("nature", "ash", "white_ash", "crimson_spore", "warped_spore", "spore_blossom_air", "mycelium", "snowflake", "freezing",
					"cherry_leaves", "pale_oak_leaves", "tinted_leaves", "orange_poplar_leaves", "red_poplar_leaves", "yellow_poplar_leaves", "firefly"),
			new Kind("creatures", "egg_crack", "elder_guardian", "glow", "glow_squid_ink", "squid_ink", "sneeze", "spit", "item_slime", "sulfur_cube_goo", "trail",
					"pause_mob_growth", "reset_mob_growth"),
			new Kind("caves", "sculk_*", "shriek", "trial_spawner_detection*", "vault_connection", "ominous_spawning", "geyser*", "noxious_gas*", "sulfur_bubbles"),
			new Kind("items", "item", "item_cobweb", "item_snowball", "scrape", "wax_on", "wax_off", "block_marker"),
			this.others);
	/** Made when somebody asks for them. The file can have some that this version of the game doesn't know, and they stay in it. */
	private final Map<String, One> ones = new LinkedHashMap<>();
	private boolean changes;

	public Particles() {
		super("particles", Group.WORLD, Icon.SPARK, false);
	}

	private static String readable(String name) {
		String words = name.substring(name.indexOf(':') + 1).replace('_', ' ').replace('/', ' ').strip();
		return words.isEmpty() ? name : words.substring(0, 1).toUpperCase(Locale.ROOT) + words.substring(1);
	}

	public static String name(Identifier id) {
		return id.getNamespace().equals(Identifier.DEFAULT_NAMESPACE) ? id.getPath() : id.toString();
	}

	public List<Kind> kinds() {
		return this.kinds;
	}

	/** @param name see {@link #name(Identifier)} */
	public One one(String name) {
		return this.ones.computeIfAbsent(name, One::new);
	}

	/** Whether anything is different than in the game itself at the moment. */
	public boolean changes() {
		return this.changes;
	}

	@Override
	protected List<Option<?>> more() {
		return Stream.concat(this.kinds.stream().map(kind -> kind.options), this.ones.values().stream().map(one -> one.options))
				.<Option<?>>flatMap(options -> options.all().stream()).toList();
	}

	@Override
	protected void restoreMore(Map<String, JsonPrimitive> saved) {
		saved.keySet().stream().filter(key -> key.contains("/") && !key.startsWith("group.")).map(key -> key.substring(0, key.lastIndexOf('/'))).distinct()
				.forEach(this::one);
		Options.restore(this.more(), saved, "The feature particles");
	}

	@Override
	protected void resetMore() {
		this.more().forEach(Option::reset);
	}

	@Override
	public void changed() {
		this.changes = this.isOn() && Stream.concat(this.options().stream(), this.more().stream()).anyMatch(option -> option.isChanged() || option.isDecided());
	}
}
