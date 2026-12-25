//? file <=1.21.11
package io.github.dpotentt.potentclient.mixin.feature;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import io.github.dpotentt.potentclient.feature.Features;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The time that the sky is drawn for. */
@Mixin(ClientLevel.ClientLevelData.class)
abstract class OldClockMixin {
	@ModifyReturnValue(method = "getDayTime", at = @At("RETURN"))
	private long potentClient$time(long ticks) {
		return Features.SKY_TIME.show(ticks);
	}
}
