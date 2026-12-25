//? file >=26.4
package io.github.dpotentt.potentclient.mixin.feature;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.dpotentt.potentclient.feature.Features;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.debug.DebugGroupContents;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/** The colours of the debug screen. */
@Mixin(DebugGroupContents.class)
abstract class DebugGroupContentsMixin {
	@ModifyConstant(method = "extract", constant = @Constant(intValue = 0x90303030))
	private int potentClient$title(int color) {
		return Features.DEBUG_SCREEN.isOn() ? Features.DEBUG_SCREEN.background(true) : color;
	}

	@ModifyConstant(method = "extract", constant = @Constant(intValue = 0x90505050))
	private int potentClient$background(int color) {
		return Features.DEBUG_SCREEN.isOn() ? Features.DEBUG_SCREEN.background(false) : color;
	}

	@WrapOperation(method = "extract", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;text(Lnet/minecraft/client/gui/Font;Ljava/lang/String;IIIZ)V"))
	private void potentClient$line(GuiGraphicsExtractor graphics, Font font, String text, int x, int y, int color, boolean shadow, Operation<Void> original) {
		if (!Features.DEBUG_SCREEN.isOn()) {
			original.call(graphics, font, text, x, y, color, shadow);
		} else if (text.endsWith(":")) {
			original.call(graphics, font, text, x, y, Features.DEBUG_SCREEN.nameColor(), Features.DEBUG_SCREEN.hasShadow());
		} else {
			graphics.text(font, Features.DEBUG_SCREEN.colored(text), x, y, Features.DEBUG_SCREEN.valueColor(), Features.DEBUG_SCREEN.hasShadow());
		}
	}

	@WrapOperation(method = "extract", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;text(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;IIIZ)V"))
	private void potentClient$value(GuiGraphicsExtractor graphics, Font font, Component text, int x, int y, int color, boolean shadow,
			Operation<Void> original) {
		if (!Features.DEBUG_SCREEN.isOn()) {
			original.call(graphics, font, text, x, y, color, shadow);
			return;
		}
		// The titles are white, and stay like that. Values may have their own colours.
		boolean title = color == -1;
		Component shown = title || !text.getSiblings().isEmpty() || !text.getStyle().isEmpty() ? text : Features.DEBUG_SCREEN.value(text.getString());
		original.call(graphics, font, shown, x, y, title ? color : Features.DEBUG_SCREEN.valueColor(), Features.DEBUG_SCREEN.hasShadow());
	}
}
