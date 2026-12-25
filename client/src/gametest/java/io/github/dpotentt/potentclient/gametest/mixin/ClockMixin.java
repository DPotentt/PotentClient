package io.github.dpotentt.potentclient.gametest.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import io.github.dpotentt.potentclient.gametest.Scenes;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Time goes by five times as fast while pictures are taken of a world where nothing moves. */
@Mixin(Minecraft.class)
abstract class ClockMixin {
	@ModifyReturnValue(method = "getTickTargetMillis", at = @At("RETURN"))
	private float hurry(float millisecondsPerTick) {
		return Scenes.isHurrying() ? 1000f / Scenes.TICKS_PER_SECOND : millisecondsPerTick;
	}
}
