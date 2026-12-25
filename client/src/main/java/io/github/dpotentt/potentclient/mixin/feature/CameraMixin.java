package io.github.dpotentt.potentclient.mixin.feature;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.dpotentt.potentclient.feature.Features;
import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Where the camera looks, and how much of the world it sees. */
@Mixin(Camera.class)
abstract class CameraMixin {
	@WrapOperation(method = "alignWithEntity", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getViewYRot(F)F"))
	private float potentClient$yaw(Entity entity, float partialTicks, Operation<Float> original) {
		return Features.FREE_LOOK.isActive(entity) ? Features.FREE_LOOK.yaw() : original.call(entity, partialTicks);
	}

	@WrapOperation(method = "alignWithEntity", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getViewXRot(F)F"))
	private float potentClient$pitch(Entity entity, float partialTicks, Operation<Float> original) {
		return Features.FREE_LOOK.isActive(entity) ? Features.FREE_LOOK.pitch() : original.call(entity, partialTicks);
	}

	//? if >=26.1
	@ModifyReturnValue(method = "calculateFov", at = @At("RETURN"))
	private float potentClient$zoom(float angle) {
		return Features.ZOOM.narrow(angle);
	}
	//? end
}
