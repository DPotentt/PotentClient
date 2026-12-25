package io.github.dpotentt.potentclient.features;

import io.github.dpotentt.potentclient.feature.Feature;
import io.github.dpotentt.potentclient.feature.Option;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import java.time.LocalTime;
import java.util.Locale;
import java.util.function.LongSupplier;
import net.minecraft.network.chat.Component;

/** What the sky looks like. The server's own time and weather go on as before. */
public final class Sky {
	private static final int DAY = 24000;

	private Sky() {
	}

	public static final class Time extends Feature {
		enum Source {
			/** The time stands still. */
			FIXED,
			/** The time of the computer. */
			COMPUTER
		}

		private final Option.Choice<Source> source = this.options.choice("time_source", Source.FIXED);
		private Option.Range hour;
		private boolean isReal;

		public Time() {
			super("sky_time", Group.WORLD, Icon.CLOCK, false);
			this.options.when(() -> this.source.get() == Source.FIXED, () ->
					this.hour = this.options.number("time_hour", 12, 0, 23.75f, 0.25f, Time::shown));
		}

		private static Component shown(float hour) {
			return Component.literal(String.format(Locale.ROOT, "%d:%02d", (int) hour, Math.round(hour % 1 * 60)));
		}

		/** @param ticks since the world began */
		public long show(long ticks) {
			if (!this.isOn() || this.isReal) {
				return ticks;
			}
			float hour = this.source.get() == Source.COMPUTER ? LocalTime.now().toSecondOfDay() / 3600f : this.hour.get();
			// A day of the game begins at six o'clock in the morning. The day stays the same because of the moon.
			return Math.floorDiv(ticks, DAY) * DAY + (long) ((hour + 18) % 24 * 1000);
		}

		/** Asks for the time that it really is there. */
		public long real(LongSupplier ask) {
			boolean before = this.isReal;
			this.isReal = true;
			try {
				return ask.getAsLong();
			} finally {
				this.isReal = before;
			}
		}
	}

	public static final class Weather extends Feature {
		enum Kind {
			CLEAR, RAIN, THUNDER
		}

		private final Option.Choice<Kind> kind = this.options.choice("weather", Kind.CLEAR);
		private boolean isReal;

		public Weather() {
			super("sky_weather", Group.WORLD, Icon.CLOUD, false);
		}

		public float rain(float real) {
			return !this.isOn() || this.isReal ? real : this.kind.get() == Kind.CLEAR ? 0 : 1;
		}

		public float thunder(float real) {
			return !this.isOn() || this.isReal ? real : this.kind.get() == Kind.THUNDER ? 1 : 0;
		}

		/** What the player can do in the rain depends on whether it really rains. */
		public boolean setReal(boolean real) {
			boolean before = this.isReal;
			this.isReal = real;
			return before;
		}
	}
}
