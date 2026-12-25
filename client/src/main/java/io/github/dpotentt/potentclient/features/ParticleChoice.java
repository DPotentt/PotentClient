package io.github.dpotentt.potentclient.features;

import io.github.dpotentt.potentclient.feature.Option;
import io.github.dpotentt.potentclient.feature.Options;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** What the player has chosen about some particles: about all of them, about one group, or about a single one. */
public final class ParticleChoice {
	static final int COLOR = 0xFFC084FC;
	private static final float MOST = 3;
	private static final float SMALLEST = 0.25f;
	private static final float STEP = 0.05f;

	/** Nothing for all of them together, because the feature itself is the switch for that. */
	public final Option.@Nullable Switch shown;
	public final Option.Range amount;
	public final Option.Range size;
	public final Option.Switch colored;
	public final Option.Color color;

	private ParticleChoice(Option.@Nullable Switch shown, Options options, String amount, String size, String colored, String color) {
		this.shown = shown;
		this.amount = options.number(amount, 1, 0, MOST, STEP, Options::percent);
		this.size = options.number(size, 1, SMALLEST, MOST, STEP, Options::percent);
		this.colored = options.onOff(colored, false);
		Option.Color[] made = new Option.Color[1];
		options.when(this.colored::on, () -> made[0] = options.color(color, COLOR));
		this.color = made[0];
	}

	static ParticleChoice ofAll(Options options) {
		return new ParticleChoice(null, options, "particle_amount", "particle_size", "particle_own_color", "particle_color");
	}

	/** @param options of its own, which have to begin with a prefix */
	static ParticleChoice of(Option.Switch shown, Options options) {
		return new ParticleChoice(shown, options, "amount", "size", "own_color", "color");
	}

	public boolean isShown() {
		return this.shown == null || this.shown.on();
	}

	/** In the order in which the player sees them, without the switch. */
	public List<Option<?>> looks() {
		return List.of(this.amount, this.size, this.colored, this.color);
	}
}
