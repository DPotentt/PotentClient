package io.github.dpotentt.potentclient.mixin.feature;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import io.github.dpotentt.potentclient.feature.Features;
//? if >=26.2
import net.minecraft.client.renderer.SubmitNodeCollection;
//? else
//- import net.minecraft.client.renderer.feature.NameTagFeatureRenderer;
//? end
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** How dark it is behind the names. */
//? if >=26.2
@Mixin(SubmitNodeCollection.class)
//? else
//- @Mixin(NameTagFeatureRenderer.Storage.class)
//? end
abstract class NameTagBackgroundMixin {
	//? if >=26.2
	@ModifyExpressionValue(method = "submitNameTag", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/state/OptionsRenderState;getBackgroundOpacity(F)F"))
	//? elif >=26.1
	//- @ModifyExpressionValue(method = "add", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/state/OptionsRenderState;getBackgroundOpacity(F)F"))
	//? else
	//- @ModifyExpressionValue(method = "add", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Options;getBackgroundOpacity(F)F"))
	//? end
	private float potentClient$background(float opacity) {
		return Features.NAME_TAGS.isOn() ? Features.NAME_TAGS.background() : opacity;
	}
}
