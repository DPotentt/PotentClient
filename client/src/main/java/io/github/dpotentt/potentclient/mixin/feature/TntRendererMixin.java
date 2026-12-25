package io.github.dpotentt.potentclient.mixin.feature;

import io.github.dpotentt.potentclient.feature.Features;
import net.minecraft.client.renderer.entity.TntRenderer;
import net.minecraft.client.renderer.entity.state.TntRenderState;
import net.minecraft.world.entity.item.PrimedTnt;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The time above the TNT. */
@Mixin(TntRenderer.class)
abstract class TntRendererMixin {
	@Inject(method = "extractRenderState(Lnet/minecraft/world/entity/item/PrimedTnt;Lnet/minecraft/client/renderer/entity/state/TntRenderState;F)V", at = @At("RETURN"))
	private void potentClient$time(PrimedTnt tnt, TntRenderState state, float partialTicks, CallbackInfo info) {
		if (Features.TNT_TIMER.isOn()) {
			Features.TNT_TIMER.write(state, tnt.getBbHeight());
		}
	}
}
