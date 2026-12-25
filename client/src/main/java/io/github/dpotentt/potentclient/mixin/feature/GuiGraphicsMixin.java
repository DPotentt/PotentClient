package io.github.dpotentt.potentclient.mixin.feature;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.dpotentt.potentclient.feature.Features;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipPositioner;
import org.joml.Vector2i;
import org.joml.Vector2ic;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Boxes next to the mouse that don't fit on the screen can be moved with the wheel. */
@Mixin(GuiGraphicsExtractor.class)
abstract class GuiGraphicsMixin {
	@WrapOperation(method = "tooltip", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/screens/inventory/tooltip/ClientTooltipPositioner;positionTooltip(IIIIII)Lorg/joml/Vector2ic;"))
	private Vector2ic potentClient$scrolled(ClientTooltipPositioner positioner, int screenWidth, int screenHeight, int x, int y, int width, int height,
			Operation<Vector2ic> original) {
		Vector2ic place = original.call(positioner, screenWidth, screenHeight, x, y, width, height);
		if (!Features.TOOLTIPS.isOn()) {
			return place;
		}
		return new Vector2i(place.x(), place.y() + Features.TOOLTIPS.scrolled(width, height, place.y(), screenHeight));
	}
}
