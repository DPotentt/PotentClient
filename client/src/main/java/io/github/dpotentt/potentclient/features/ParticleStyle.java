package io.github.dpotentt.potentclient.features;

import io.github.dpotentt.potentclient.feature.Features;
import io.github.dpotentt.potentclient.modules.ParticleLook;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import org.jspecify.annotations.Nullable;

/** How particles of one kind are at the moment: what the player has chosen, and what a module makes of it. */
public final class ParticleStyle {
	/** What every particle remembers about itself (see SingleQuadParticleMixin). */
	public interface Particle {
		void potentClient$style(ParticleStyle style);

		/** Whether it is known already what kind it is. */
		boolean potentClient$hasStyle();

		/** @param color that this one has whatever its kind, or 0 */
		void potentClient$tint(int color);
	}

	/** So many of one kind would only make the game slow. */
	private static final float MOST = 10;
	/** Even black ones show a colour that somebody has chosen. */
	private static final int DARKEST = 80;

	private static final Map<ParticleType<?>, ParticleStyle> BY_TYPE = new IdentityHashMap<>();
	private static final Map<String, ParticleStyle> BY_NAME = new HashMap<>();

	/** Whose pieces are being made now, and how many of them stay. */
	private static @Nullable ParticleStyle pieces;
	private static float staying;

	private final Particles.One chosen;
	private final ParticleLook look;

	private ParticleStyle(String name) {
		this.chosen = Features.PARTICLES.one(name);
		this.look = ParticleLook.of(name);
	}

	public static ParticleStyle of(ParticleType<?> type) {
		return BY_TYPE.computeIfAbsent(type, asked -> {
			Identifier id = BuiltInRegistries.PARTICLE_TYPE.getKey(asked);
			return of(id == null ? "" : Particles.name(id));
		});
	}

	/** @param name as in {@link Particles#one} */
	public static ParticleStyle of(String name) {
		return BY_NAME.computeIfAbsent(name, ParticleStyle::new);
	}

	/**
	 * The game makes the pieces of blocks all at once, and doesn't say what they are.
	 *
	 * @param name what they are called here
	 * @param make makes them once, as the game does
	 */
	public static void pieces(String name, Runnable make) {
		if (!any()) {
			make.run();
			return;
		}
		ParticleStyle style = of(name);
		float amount = style.amount();
		int times = (int) Math.ceil(amount);
		pieces = style;
		staying = amount / times;
		try {
			for (int i = 0; i < times; i++) {
				make.run();
			}
		} finally {
			pieces = null;
		}
	}

	/** @param piece of a block, of which nothing is known yet @return whether it can stay */
	public static boolean takePiece(Particle piece) {
		if (pieces != null) {
			piece.potentClient$style(pieces);
			return staying >= 1 || ThreadLocalRandom.current().nextFloat() < staying;
		}
		ParticleStyle style = of(Particles.BREAKING);
		piece.potentClient$style(style);
		return style.howMany() > 0;
	}

	/** Whether any particles aren't as in the game itself. Nothing else has to be asked if not. */
	public static boolean any() {
		return Features.PARTICLES.changes() || ParticleLook.any();
	}

	/** @return how many there should be instead of one */
	public float amount() {
		float amount = Features.PARTICLES.changes() ? this.chosen.amount() : 1;
		return Math.min(ParticleLook.any() ? amount * this.look.amount() : amount, MOST);
	}

	/** @return a whole number of them, and what is in between is left to chance */
	public int howMany() {
		float amount = this.amount();
		int whole = (int) amount;
		return whole + (ThreadLocalRandom.current().nextFloat() < amount - whole ? 1 : 0);
	}

	public float size() {
		float size = Features.PARTICLES.changes() ? this.chosen.size() : 1;
		return ParticleLook.any() ? size * this.look.size() : size;
	}

	/** @return 0 if it keeps its own */
	public int color() {
		int color = ParticleLook.any() ? this.look.color() : 0;
		return color == 0 && Features.PARTICLES.changes() ? this.chosen.color() : color;
	}

	/** The new colour, about as bright as the old one was. */
	public static int tint(int color, int to) {
		int bright = Math.max(ARGB.red(color), Math.max(ARGB.green(color), ARGB.blue(color)));
		bright = DARKEST + bright * (255 - DARKEST) / 255;
		return ARGB.multiply(ARGB.color(ARGB.alpha(color), bright, bright, bright), to);
	}
}
