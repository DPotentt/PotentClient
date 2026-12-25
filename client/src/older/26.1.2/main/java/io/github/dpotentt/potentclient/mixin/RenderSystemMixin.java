package io.github.dpotentt.potentclient.mixin;

import io.github.dpotentt.potentclient.PotentClient;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The graphics driver stays until no thread in the background needs it. */
@Mixin(Minecraft.class)
abstract class RenderSystemMixin {
	@Inject(method = "close", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Util;shutdownExecutors()V", shift = At.Shift.AFTER))
	private void waitForShaders(CallbackInfo info) {
		PotentClient.SHADERS.close();
	}
}
