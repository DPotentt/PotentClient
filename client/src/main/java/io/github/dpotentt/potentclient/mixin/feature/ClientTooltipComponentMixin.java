package io.github.dpotentt.potentclient.mixin.feature;

import io.github.dpotentt.potentclient.features.Tooltips;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The game only knows its own pictures in the boxes next to the mouse. */
@Mixin(ClientTooltipComponent.class)
interface ClientTooltipComponentMixin {
	@Inject(method = "create(Lnet/minecraft/world/inventory/tooltip/TooltipComponent;)Lnet/minecraft/client/gui/screens/inventory/tooltip/ClientTooltipComponent;",
			at = @At("HEAD"), cancellable = true)
	private static void potentClient$create(TooltipComponent component, CallbackInfoReturnable<ClientTooltipComponent> info) {
		ClientTooltipComponent own = Tooltips.drawn(component);
		if (own != null) {
			info.setReturnValue(own);
		}
	}
}
