package io.github.dpotentt.potentclient.mixin.feature;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.dpotentt.potentclient.feature.Features;
//? if >=26.3
import net.minecraft.client.renderer.FirstPersonHandsAndItemsRenderer;
//? else
//- import net.minecraft.client.renderer.ItemInHandRenderer;
//? end
import net.minecraft.world.entity.HumanoidArm;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Where the things in the player's hands are. */
//? if >=26.3
@Mixin(FirstPersonHandsAndItemsRenderer.class)
//? else
//- @Mixin(ItemInHandRenderer.class)
//? end
abstract class HeldItemsMixin {
	@Inject(method = "applyItemArmTransform", at = @At("RETURN"))
	private void potentClient$move(PoseStack pose, HumanoidArm arm, float height, CallbackInfo info) {
		if (Features.HELD_ITEMS.isOn()) {
			Features.HELD_ITEMS.move(pose, arm == HumanoidArm.RIGHT ? 1 : -1);
		}
	}
}
