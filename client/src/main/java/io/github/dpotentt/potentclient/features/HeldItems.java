package io.github.dpotentt.potentclient.features;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.dpotentt.potentclient.feature.Feature;
import io.github.dpotentt.potentclient.feature.Option;
import io.github.dpotentt.potentclient.feature.Options;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import java.util.Locale;
import net.minecraft.network.chat.Component;

/** Where the things in the player's hands are, and how big. */
public final class HeldItems extends Feature {
	private final Option.Range size = this.options.number("held_size", 1, 0.3f, 1.5f, 0.05f, Options::percent);
	private final Option.Range sideways = this.place("held_sideways");
	private final Option.Range up = this.place("held_up");
	private final Option.Range away = this.place("held_away");

	public HeldItems() {
		super("held_items", Group.WORLD, Icon.HAND, false);
	}

	private Option.Range place(String key) {
		return this.options.number(key, 0, -0.6f, 0.6f, 0.02f, value -> Component.literal(String.format(Locale.ROOT, "%+d", Math.round(value * 100))));
	}

	/** Called where the game has just moved a thing to its place. @param side 1 for the right hand, -1 for the left one */
	public void move(PoseStack pose, int side) {
		pose.translate(side * this.sideways.get(), this.up.get(), -this.away.get());
		float size = this.size.get();
		pose.scale(size, size, size);
	}
}
