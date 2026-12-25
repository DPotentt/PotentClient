package io.github.dpotentt.potentclient.mixin.feature;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.github.dpotentt.potentclient.feature.Features;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The weather that the player sees. The world of the server in the same game keeps its own. */
@Mixin(Level.class)
abstract class LevelWeatherMixin {
	@ModifyReturnValue(method = "getRainLevel", at = @At("RETURN"))
	private float potentClient$rain(float real) {
		return (Object) this instanceof ClientLevel ? Features.SKY_WEATHER.rain(real) : real;
	}

	@ModifyReturnValue(method = "getThunderLevel", at = @At("RETURN"))
	private float potentClient$thunder(float real) {
		return (Object) this instanceof ClientLevel ? Features.SKY_WEATHER.thunder(real) : real;
	}

	@WrapMethod(method = "isRaining")
	private boolean potentClient$isRaining(Operation<Boolean> original) {
		if (!((Object) this instanceof ClientLevel)) {
			return original.call();
		}
		boolean before = Features.SKY_WEATHER.setReal(true);
		boolean rains = original.call();
		Features.SKY_WEATHER.setReal(before);
		return rains;
	}

	@WrapMethod(method = "isThundering")
	private boolean potentClient$isThundering(Operation<Boolean> original) {
		if (!((Object) this instanceof ClientLevel)) {
			return original.call();
		}
		boolean before = Features.SKY_WEATHER.setReal(true);
		boolean thunders = original.call();
		Features.SKY_WEATHER.setReal(before);
		return thunders;
	}
}
