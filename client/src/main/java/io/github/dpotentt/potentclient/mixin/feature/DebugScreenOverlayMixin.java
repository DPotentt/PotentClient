//? file <=26.3
package io.github.dpotentt.potentclient.mixin.feature;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.dpotentt.potentclient.feature.Features;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.DebugScreenOverlay;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/** The colours of the debug screen. */
@Mixin(DebugScreenOverlay.class)
abstract class DebugScreenOverlayMixin {
	@ModifyConstant(method = "extractLines", constant = @Constant(intValue = 0x90505050))
	private int potentClient$background(int color) {
		return Features.DEBUG_SCREEN.isOn() ? Features.DEBUG_SCREEN.background(false) : color;
	}

	@WrapOperation(method = "extractLines", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;text(Lnet/minecraft/client/gui/Font;Ljava/lang/String;IIIZ)V"))
	private void potentClient$line(GuiGraphicsExtractor graphics, Font font, String text, int x, int y, int color, boolean shadow, Operation<Void> original) {
		if (Features.DEBUG_SCREEN.isOn()) {
			graphics.text(font, Features.DEBUG_SCREEN.colored(text), x, y, Features.DEBUG_SCREEN.valueColor(), Features.DEBUG_SCREEN.hasShadow());
		} else {
			original.call(graphics, font, text, x, y, color, shadow);
		}
	}
}
