//? file <=1.21.11
package io.github.dpotentt.potentclient.mixin.feature;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import io.github.dpotentt.potentclient.feature.Features;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.world.effect.MobEffects;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** How bright the light of the world is. */
@Mixin(LightTexture.class)
abstract class OldLightMixin {
	@ModifyExpressionValue(method = "updateLightTexture", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/dimension/DimensionType;ambientLight()F"))
	private float potentClient$brighter(float light) {
		// With any light of its own, the world would be drawn without the darkness that a warden brings.
		boolean dark = Minecraft.getInstance().player.hasEffect(MobEffects.DARKNESS);
		return Features.LIGHT.isOn() && !dark ? Math.max(light, Features.LIGHT.least()) : light;
	}
}
