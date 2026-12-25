package io.github.dpotentt.potentclient.mixin.feature;

//? if >=26.1
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
//? else
//- import com.llamalad7.mixinextras.sugar.Local;
//? end
import io.github.dpotentt.potentclient.feature.Features;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.fog.FogRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
//? if <=1.21.11
//- import org.spongepowered.asm.mixin.injection.Inject;
//- import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
//? end

/** How far one can see. */
@Mixin(FogRenderer.class)
abstract class FogRendererMixin {
	//? if >=26.1
	@ModifyReturnValue(method = "setupFog", at = @At("RETURN"))
	private FogData potentClient$fog(FogData fog, Camera camera) {
		if (Features.FOG.isOn()) {
			Features.FOG.change(fog, camera);
		}
		return fog;
	}
	//? else
	//- @Inject(method = "setupFog", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/RenderSystem;getDevice()Lcom/mojang/blaze3d/systems/GpuDevice;"))
	//- private void potentClient$fog(CallbackInfoReturnable<?> info, @Local(argsOnly = true) Camera camera, @Local FogData fog) {
	//- 	if (Features.FOG.isOn()) {
	//- 		Features.FOG.change(fog, camera);
	//- 	}
	//- }
	//? end
}
