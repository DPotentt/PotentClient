package io.github.dpotentt.potentclient.mixin.feature;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import io.github.dpotentt.potentclient.feature.Features;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.world.entity.Entity;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The game shows every name but the one of the player that the camera belongs to. */
@Mixin(LivingEntityRenderer.class)
abstract class LivingEntityRendererMixin {
	@ModifyExpressionValue(method = "shouldShowName(Lnet/minecraft/world/entity/LivingEntity;D)Z",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;getCameraEntity()Lnet/minecraft/world/entity/Entity;"))
	private @Nullable Entity potentClient$own(@Nullable Entity camera) {
		return Features.NAME_TAGS.isOn() && Features.NAME_TAGS.showsOwn() ? null : camera;
	}
}
