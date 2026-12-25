package io.github.dpotentt.potentclient.feature;

import com.google.gson.JsonPrimitive;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/**
 * Something that the player can set for a feature or for one element of the HUD, such as whether it has a background.
 *
 * @param <T> what kind of value it has
 */
public abstract sealed class Option<T> {
	private final String key;
	private final Component name;
	private final T start;
	private T value;
	/** What a module wants instead. It is never saved. */
	private @Nullable T decided;
	private @Nullable Component explanation;
	private @Nullable BooleanSupplier needed;

	private Option(String key, Component name, T start) {
		this.key = key;
		this.name = name;
		this.start = start;
		this.value = start;
	}

	/** @param key what it is called in the file; it must stay the same in later releases */
	public static Switch onOff(String key, Component name, boolean start) {
		return new Switch(key, name, start);
	}

	/**
	 * @param step  from one possible value to the next
	 * @param shown what the player reads for a value
	 */
	public static Range number(String key, Component name, float start, float from, float to, float step, Function<Float, Component> shown) {
		return new Range(key, name, start, from, to, step, shown);
	}

	/** @param shown what the player reads for a value */
	public static <E extends Enum<E>> Choice<E> choice(String key, Component name, E start, Function<E, Component> shown) {
		return new Choice<>(key, name, start, shown);
	}

	/** @param start with its opacity in the highest byte, as everywhere in the game */
	public static Color color(String key, Component name, int start) {
		return new Color(key, name, new Tint(start, false));
	}

	public final String key() {
		return this.key;
	}

	public final Component name() {
		return this.name;
	}

	/** A sentence about it, or nothing. */
	public final @Nullable Component explanation() {
		return this.explanation;
	}

	final void explain(Component explanation) {
		this.explanation = explanation;
	}

	/** Whether it changes anything at the moment. Something else may have to be switched on for that. */
	public final boolean isNeeded() {
		return this.needed == null || this.needed.getAsBoolean();
	}

	final void neededIf(BooleanSupplier needed) {
		this.needed = needed;
	}

	/** What counts at the moment. */
	public final T get() {
		T now = this.decided;
		return now == null ? this.value : now;
	}

	/** What the player has chosen, whatever a module makes of it. */
	public final T own() {
		return this.value;
	}

	public final boolean isDecided() {
		return this.decided != null;
	}

	/** @param value nothing leaves it to the player again @return whether it is another one than before */
	public final boolean decide(@Nullable T value) {
		T before = this.get();
		this.decided = value;
		return !this.get().equals(before);
	}

	public void set(T to) {
		this.value = to;
	}

	public final void reset() {
		this.value = this.start;
	}

	public final boolean isChanged() {
		return !this.value.equals(this.start);
	}

	public abstract JsonPrimitive write();

	/** @throws RuntimeException if this isn't one of its values */
	public abstract void read(JsonPrimitive saved);

	/** On or off. */
	public static final class Switch extends Option<Boolean> {
		private Switch(String key, Component name, boolean start) {
			super(key, name, start);
		}

		/** The same as {@link #get}, but reads better in a condition. */
		public boolean on() {
			return this.get();
		}

		@Override
		public JsonPrimitive write() {
			return new JsonPrimitive(this.own());
		}

		@Override
		public void read(JsonPrimitive saved) {
			if (!saved.isBoolean()) {
				throw new IllegalArgumentException(saved + " isn't true or false");
			}
			this.set(saved.getAsBoolean());
		}
	}

	/** A number between two others. */
	public static final class Range extends Option<Float> {
		private final float from;
		private final float to;
		private final float step;
		private final Function<Float, Component> shown;

		private Range(String key, Component name, float start, float from, float to, float step, Function<Float, Component> shown) {
			super(key, name, start);
			this.from = from;
			this.to = to;
			this.step = step;
			this.shown = shown;
		}

		public float from() {
			return this.from;
		}

		public float to() {
			return this.to;
		}

		public float step() {
			return this.step;
		}

		public int whole() {
			return Math.round(this.get());
		}

		public Component shown(float number) {
			return this.shown.apply(number);
		}

		/** Takes the closest value that is possible. */
		@Override
		public void set(Float to) {
			float steps = Math.round((Math.clamp(to, this.from, this.to) - this.from) / this.step);
			super.set(Math.min(this.to, Math.round((this.from + steps * this.step) * 1000) / 1000f));
		}

		@Override
		public JsonPrimitive write() {
			return new JsonPrimitive(this.own());
		}

		@Override
		public void read(JsonPrimitive saved) {
			float number = saved.getAsFloat();
			if (!Float.isFinite(number)) {
				throw new IllegalArgumentException(saved + " isn't a number");
			}
			this.set(number);
		}
	}

	/** One of a few values. */
	public static final class Choice<E extends Enum<E>> extends Option<E> {
		private final Class<E> type;
		private final Function<E, Component> shown;

		private Choice(String key, Component name, E start, Function<E, Component> shown) {
			super(key, name, start);
			this.type = start.getDeclaringClass();
			this.shown = shown;
		}

		public List<E> values() {
			return List.of(this.type.getEnumConstants());
		}

		public Component shown(E one) {
			return this.shown.apply(one);
		}

		@Override
		public JsonPrimitive write() {
			return new JsonPrimitive(this.own().name().toLowerCase(Locale.ROOT));
		}

		@Override
		public void read(JsonPrimitive saved) {
			this.set(Enum.valueOf(this.type, saved.getAsString().toUpperCase(Locale.ROOT)));
		}
	}

	/** A colour, which can also go through the whole rainbow. */
	public static final class Color extends Option<Tint> {
		private Color(String key, Component name, Tint start) {
			super(key, name, start);
		}

		/** How it looks at this moment. */
		public int now() {
			return this.get().now();
		}

		@Override
		public JsonPrimitive write() {
			return new JsonPrimitive(this.own().toString());
		}

		@Override
		public void read(JsonPrimitive saved) {
			this.set(Tint.parse(saved.getAsString()));
		}
	}
}
