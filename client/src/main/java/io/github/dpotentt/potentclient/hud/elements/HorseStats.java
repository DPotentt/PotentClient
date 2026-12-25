package io.github.dpotentt.potentclient.hud.elements;

import io.github.dpotentt.potentclient.hud.Anchor;
import io.github.dpotentt.potentclient.hud.Spot;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import java.util.Locale;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.equine.AbstractHorse;

/** How good a horse is, while the player rides it or looks at it. */
final class HorseStats extends TextElement {
	HorseStats() {
		super("horse_stats", Icon.HORSE, Spot.at(Anchor.RIGHT, -4, 60).shown(false), 250);
		this.withLook(false);
	}

	@Override
	protected void write(boolean example) {
		if (example) {
			this.show(0.25, 0.8, 24);
			return;
		}
		Entity entity = this.game.player.getVehicle() instanceof AbstractHorse ridden ? ridden : this.game.crosshairPickEntity;
		if (entity instanceof AbstractHorse horse) {
			this.show(horse.getAttributeBaseValue(Attributes.MOVEMENT_SPEED), horse.getAttributeBaseValue(Attributes.JUMP_STRENGTH), horse.getMaxHealth());
		}
	}

	private void show(double speed, double jump, float health) {
		// What a horse with this speed runs in a second. The best one has 0.3375.
		this.line("speed", text("%.1f m/s", speed * 42.16), Colors.of((float) ((speed - 0.1125) / 0.225)));
		this.line("jump", text("%.1f m", height(jump)), Colors.of((float) ((jump - 0.4) / 0.6)));
		this.line("health", text("%.0f ♥", health / 2.0), Colors.of((health - 15) / 15));
	}

	/** Goes through the ticks of a jump: the speed gets lower by 0.08 and then by 2 percent in each. */
	private static double height(double strength) {
		double height = 0;
		for (double speed = strength; speed > 0; speed = (speed - 0.08) * 0.98) {
			height += speed;
		}
		return height;
	}

	private static Component text(String format, double value) {
		return Component.literal(String.format(Locale.ROOT, format, value));
	}
}
