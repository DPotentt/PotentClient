package io.github.dpotentt.potentclient.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import io.github.dpotentt.potentclient.drawing.Unseen;
import io.github.dpotentt.potentclient.hud.PotentHud;
import io.github.dpotentt.potentclient.ui.OwnScreens;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.Hud;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Our HUD is drawn after the game's own one, and below every screen. */
@Mixin(Hud.class)
abstract class HudMixin {
	@Inject(method = "extractRenderState", at = @At("TAIL"))
	private void potentClient$elements(GuiGraphicsExtractor graphics, CallbackInfo info) {
		PotentHud.draw(graphics);
	}

	@Inject(method = "extractCrosshair", at = @At("HEAD"), cancellable = true)
	private void potentClient$noCrosshair(GuiGraphicsExtractor graphics, CallbackInfo info) {
		if (OwnScreens.needTheMiddle()) {
			info.cancel();
		}
	}

	@WrapWithCondition(method = "extractVignette", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;blit("
			+ "Lnet/minecraft/client/gui/GuiPipeline;Lnet/minecraft/resources/Identifier;IIFFIIIII)V"))
	private boolean isVignetteNeeded(GuiGraphicsExtractor graphics, GuiPipeline pipeline, Identifier texture, int x, int y, float u, float v,
			int width, int height, int textureWidth, int textureHeight, int color) {
		return Unseen.isVignetteNeeded(color);
	}
}
