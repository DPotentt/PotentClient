//? file >=26.2
package io.github.dpotentt.potentclient.mixin;

import com.mojang.renderpearl.api.device.GpuBackend;
import io.github.dpotentt.potentclient.renderer.WgpuBackend;
import net.minecraft.client.PreferredGraphicsApi;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The list of renderers that the game tries, one after the other, until one of them works. */
@Mixin(PreferredGraphicsApi.class)
abstract class PreferredGraphicsApiMixin {
	@Inject(method = "getBackendsToTry", at = @At("RETURN"), cancellable = true)
	private void potentClient$ownRenderer(CallbackInfoReturnable<GpuBackend[]> info) {
		info.setReturnValue(WgpuBackend.inFrontOf(info.getReturnValue()));
	}
}
