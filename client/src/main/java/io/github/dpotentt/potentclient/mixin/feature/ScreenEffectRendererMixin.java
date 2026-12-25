package io.github.dpotentt.potentclient.mixin.feature;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.PoseStack;
import io.github.dpotentt.potentclient.feature.Features;
//? if <=26.1.2
//- import net.minecraft.client.renderer.MultiBufferSource;
//? end
import net.minecraft.client.renderer.ScreenEffectRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Flames that don't hide everything, and a totem that doesn't fly through the view. */
@Mixin(ScreenEffectRenderer.class)
abstract class ScreenEffectRendererMixin {
	//? if >=26.2
	@WrapMethod(method = "submitFire")
	private static void potentClient$fire(PoseStack pose, SubmitNodeCollector target, TextureAtlasSprite sprite, Operation<Void> original) {
	//? else
	//- @WrapMethod(method = "renderFire")
	//- private static void potentClient$fire(PoseStack pose, MultiBufferSource target, TextureAtlasSprite sprite, Operation<Void> original) {
	//? end
		if (!Features.OVERLAYS.isOn()) {
			original.call(pose, target, sprite);
			return;
		}
		float height = Features.OVERLAYS.fire();
		if (height > 0) {
			pose.pushPose();
			pose.translate(0, (height - 1) * 0.6f, 0);
			original.call(pose, target, sprite);
			pose.popPose();
		}
	}

	@Inject(method = "renderItemActivationAnimation", at = @At("HEAD"), cancellable = true)
	private void potentClient$totem(CallbackInfo info) {
		if (Features.OVERLAYS.isOn() && Features.OVERLAYS.hidesTotem()) {
			info.cancel();
		}
	}
}
