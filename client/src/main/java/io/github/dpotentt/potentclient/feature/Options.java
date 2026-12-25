package io.github.dpotentt.potentclient.feature;

import com.google.gson.JsonPrimitive;
import io.github.dpotentt.potentclient.PotentClient;
import io.github.dpotentt.potentclient.ui.Texts;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/**
 * The options of one of Potent Client's own features or elements, in the order in which the player sees them. Their
 * names are among the texts as {@code option.<key>}, and an explanation can be there as {@code option.<key>.hint}.
 */
public final class Options {
	private final String prefix;
	private final List<Option<?>> all = new ArrayList<>();
	private @Nullable BooleanSupplier needed;

	public Options() {
		this("");
	}

	/** @param prefix stands before their keys in the file, for things of which there are many that have the same options */
	public Options(String prefix) {
		this.prefix = prefix;
	}

	public List<Option<?>> all() {
		return Collections.unmodifiableList(this.all);
	}

	public Option.Switch onOff(String key, boolean start) {
		return this.add(Option.onOff(this.prefix + key, name(key), start), key);
	}

	public Option.Range number(String key, float start, float from, float to, float step, Function<Float, Component> shown) {
		return this.add(Option.number(this.prefix + key, name(key), start, from, to, step, shown), key);
	}

	/** The names of the values are among the texts as {@code option.<key>.<value>}. */
	public <E extends Enum<E>> Option.Choice<E> choice(String key, E start) {
		return this.add(Option.choice(this.prefix + key, name(key), start, value -> Texts.of("option." + key + "." + value.name().toLowerCase(Locale.ROOT))), key);
	}

	public Option.Color color(String key, int start) {
		return this.add(Option.color(this.prefix + key, name(key), start), key);
	}

	/** The options that are made inside only do something while that is so. */
	public void when(BooleanSupplier needed, Runnable make) {
		BooleanSupplier before = this.needed;
		this.needed = before == null ? needed : () -> before.getAsBoolean() && needed.getAsBoolean();
		make.run();
		this.needed = before;
	}

	private static Component name(String key) {
		return Texts.of("option." + key);
	}

	private <O extends Option<?>> O add(O option, String text) {
		if (this.all.stream().anyMatch(other -> other.key().equals(option.key()))) {
			throw new IllegalArgumentException("There are two options called " + option.key());
		}
		String hint = "option." + text + ".hint";
		if (Texts.exists(hint)) {
			option.explain(Texts.of(hint));
		}
		if (this.needed != null) {
			option.neededIf(this.needed);
		}
		this.all.add(option);
		return option;
	}

	/** Only what the player has changed, because a later release may begin with something better. */
	public static @Nullable Map<String, JsonPrimitive> save(List<Option<?>> options) {
		Map<String, JsonPrimitive> changed = new LinkedHashMap<>();
		for (Option<?> option : options) {
			if (option.isChanged()) {
				changed.put(option.key(), option.write());
			}
		}
		return changed.isEmpty() ? null : changed;
	}

	/** What is missing or can't be used stays as it is. @param of whose options they are, for the log */
	public static void restore(List<Option<?>> options, @Nullable Map<String, JsonPrimitive> saved, Object of) {
		if (saved == null) {
			return;
		}
		for (Option<?> option : options) {
			JsonPrimitive value = saved.get(option.key());
			if (value != null) {
				try {
					option.read(value);
				} catch (RuntimeException e) {
					PotentClient.LOG.warn("{} can't have {} as its {}", of, value, option.key());
				}
			}
		}
	}

	/** How numbers are shown. */
	public static Component percent(float part) {
		return Component.literal(Math.round(part * 100) + "%");
	}

	public static Component whole(float number) {
		return Component.literal(Integer.toString(Math.round(number)));
	}

	public static Component tenths(float number) {
		return Component.literal(String.format(Locale.ROOT, "%.1f", number));
	}

	public static Component times(float number) {
		return Component.literal(String.format(Locale.ROOT, number == Math.round(number) ? "%.0f×" : "%.1f×", number));
	}

	public static Component seconds(float number) {
		return Texts.of("unit.seconds", Math.round(number));
	}

	public static Component blocks(float number) {
		return Texts.of("unit.blocks", Math.round(number));
	}
}
