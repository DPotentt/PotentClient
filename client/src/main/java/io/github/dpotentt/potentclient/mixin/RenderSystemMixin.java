package io.github.dpotentt.potentclient.mixin;

import com.mojang.blaze3d.systems.RenderSystem;
import io.github.dpotentt.potentclient.PotentClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The graphics driver stays until no thread in the background needs it. */
@Mixin(RenderSystem.class)
abstract class RenderSystemMixin {
	@Inject(method = "shutdownRenderer", at = @At("HEAD"))
	private static void waitForShaders(CallbackInfo info) {
		PotentClient.SHADERS.close();
	}
}
