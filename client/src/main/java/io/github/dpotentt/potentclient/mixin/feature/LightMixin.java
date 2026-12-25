//? file >=26.1
package io.github.dpotentt.potentclient.mixin.feature;

import io.github.dpotentt.potentclient.feature.Features;
import net.minecraft.client.renderer.LightmapRenderStateExtractor;
import net.minecraft.client.renderer.state.LightmapRenderState;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** How bright the light of the world is. */
@Mixin(LightmapRenderStateExtractor.class)
abstract class LightMixin {
	@Inject(method = "extract", at = @At("RETURN"))
	private void potentClient$brighter(LightmapRenderState state, float partialTicks, CallbackInfo info) {
		if (state.needsUpdate && Features.LIGHT.isOn()) {
			state.ambientColor = new Vector3f(state.ambientColor).max(new Vector3f(Features.LIGHT.least()));
		}
	}
}
