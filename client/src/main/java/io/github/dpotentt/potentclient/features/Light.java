package io.github.dpotentt.potentclient.features;

import io.github.dpotentt.potentclient.OwnKeys;
import io.github.dpotentt.potentclient.feature.Feature;
import io.github.dpotentt.potentclient.feature.Features;
import io.github.dpotentt.potentclient.feature.Option;
import io.github.dpotentt.potentclient.feature.Options;
import io.github.dpotentt.potentclient.ui.Texts;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

/** Dark places are as bright as the player wants. */
public final class Light extends Feature {
	private final KeyMapping key = this.key("light", OwnKeys.NONE);
	private final Option.Range strength = this.options.number("light_strength", 1, 0.05f, 1, 0.05f, Options::percent);
	private final Option.Switch message = this.options.onOff("say_so", true);

	public Light() {
		super("light", Group.WORLD, Icon.SUN, false);
	}

	@Override
	protected void checkKeys(Minecraft game) {
		while (this.key.consumeClick()) {
			this.turn(!this.isOn());
			Features.save();
			if (this.message.on()) {
				Say.above(Texts.of(this.isOn() ? "say.light.on" : "say.light.off"));
			}
		}
	}

	/** @return the least light that there is anywhere, from 0 to 1 */
	public float least() {
		return this.strength.get();
	}
}
