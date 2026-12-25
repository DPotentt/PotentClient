package io.github.dpotentt.potentclient.mixin.feature;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
//? if >=26.4
import net.minecraft.client.gui.screens.social.EntityPortraitWidget;
//? else
//- import net.minecraft.client.gui.screens.inventory.InventoryScreen;
//? end
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The figure in the inventory has no name above it, even if the player sees their own one in the world. */
//? if >=26.4
@Mixin(EntityPortraitWidget.class)
//? else
//- @Mixin(InventoryScreen.class)
//? end
abstract class InventoryScreenMixin {
	//? if >=26.4
	@ModifyReturnValue(method = "extractRenderState(Lnet/minecraft/world/entity/Entity;)Lnet/minecraft/client/renderer/entity/state/EntityRenderState;", at = @At("RETURN"))
	//? else
	//- @ModifyReturnValue(method = "extractRenderState(Lnet/minecraft/world/entity/LivingEntity;)Lnet/minecraft/client/renderer/entity/state/EntityRenderState;", at = @At("RETURN"))
	//? end
	private static EntityRenderState potentClient$noName(EntityRenderState state) {
		state.nameTag = null;
		return state;
	}
}
