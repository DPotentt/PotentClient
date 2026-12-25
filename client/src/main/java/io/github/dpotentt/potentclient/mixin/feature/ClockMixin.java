//? file >=26.1
package io.github.dpotentt.potentclient.mixin.feature;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import io.github.dpotentt.potentclient.feature.Features;
import net.minecraft.client.ClientClockManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The time that the sky is drawn for. */
//? if >=26.3
@Mixin(ClientClockManager.ClientClockInstance.class)
//? else
//- @Mixin(ClientClockManager.class)
//? end
abstract class ClockMixin {
	//? if >=26.3
	@ModifyReturnValue(method = "totalTicks", at = @At("RETURN"))
	//? else
	//- @ModifyReturnValue(method = "getTotalTicks", at = @At("RETURN"))
	//? end
	private long potentClient$time(long ticks) {
		return Features.SKY_TIME.show(ticks);
	}
}
