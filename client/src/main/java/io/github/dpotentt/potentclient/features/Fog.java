package io.github.dpotentt.potentclient.features;

import io.github.dpotentt.potentclient.feature.Feature;
import io.github.dpotentt.potentclient.feature.Option;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;

/** Which kinds of fog there are. Blindness and darkness always stay, because they are part of the game. */
public final class Fog extends Feature {
	/** So far away that there is nothing to see of it. */
	private static final float FAR = 1_000_000;

	private final Option.Switch edge = this.options.onOff("fog_edge", true);
	private final Option.Switch air = this.options.onOff("fog_air", false);
	private final Option.Switch water = this.options.onOff("fog_water", true);
	private final Option.Switch lava = this.options.onOff("fog_lava", true);
	private final Option.Switch snow = this.options.onOff("fog_snow", true);

	public Fog() {
		super("fog", Group.WORLD, Icon.FOG, false);
	}

	/** Called after the game has decided how far one can see. */
	public void change(FogData fog, Camera camera) {
		if (camera.entity() instanceof LivingEntity entity && (entity.hasEffect(MobEffects.BLINDNESS) || entity.hasEffect(MobEffects.DARKNESS))) {
			return;
		}
		boolean stays = switch (camera.getFogType()) {
			case WATER -> this.water.on();
			case LAVA -> this.lava.on();
			case POWDER_SNOW -> this.snow.on();
			default -> this.air.on();
		};
		if (!stays) {
			fog.environmentalStart = FAR;
			fog.environmentalEnd = 2 * FAR;
		}
		if (!this.edge.on()) {
			fog.renderDistanceStart = FAR;
			fog.renderDistanceEnd = 2 * FAR;
		}
	}
}
