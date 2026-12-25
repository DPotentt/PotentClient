package io.github.dpotentt.potentclient.mixin.feature;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import io.github.dpotentt.potentclient.feature.Features;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.LoadingOverlay;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The colours of the loading screen. Mojang's logo stays as it is. */
@Mixin(LoadingOverlay.class)
abstract class LoadingOverlayMixin {
	@Shadow
	private float currentProgress;

	@ModifyExpressionValue(method = "extractRenderState", at = @At(value = "INVOKE", target = "Ljava/util/function/IntSupplier;getAsInt()I"))
	private int potentClient$background(int color) {
		return Features.LOADING_SCREEN.isOn() ? Features.LOADING_SCREEN.background() : color;
	}

	@Inject(method = "extractProgressBar", at = @At("HEAD"), cancellable = true)
	private void potentClient$bar(GuiGraphicsExtractor graphics, int x0, int y0, int x1, int y1, float fade, CallbackInfo info) {
		if (Features.LOADING_SCREEN.isOn()) {
			Features.LOADING_SCREEN.drawBar(graphics, x0, y0, x1, y1, this.currentProgress, fade);
			info.cancel();
		}
	}
}
