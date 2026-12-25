package io.github.dpotentt.potentclient.mixin.feature;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.dpotentt.potentclient.feature.Features;
import io.github.dpotentt.potentclient.hud.elements.Effects;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.Hud;
import net.minecraft.network.chat.numbers.BlankFormat;
import net.minecraft.network.chat.numbers.NumberFormat;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.scores.Objective;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** What the features do with the parts of the game's own HUD. */
@Mixin(Hud.class)
abstract class HudFeaturesMixin {
	@Inject(method = "extractFood", at = @At("RETURN"))
	private void potentClient$food(GuiGraphicsExtractor graphics, Player player, int y, int right, CallbackInfo info) {
		if (Features.FOOD.isOn()) {
			Features.FOOD.drawFood(graphics, player, y, right);
		}
	}

	@Inject(method = "extractHearts", at = @At("RETURN"))
	private void potentClient$hearts(GuiGraphicsExtractor graphics, Player player, int left, int y, int rowHeight, int offset, float most,
			int current, int old, int absorption, boolean blink, CallbackInfo info) {
		if (Features.FOOD.isOn()) {
			Features.FOOD.drawHealth(graphics, player, left, y, rowHeight, most);
		}
	}

	@Inject(method = "extractEffects", at = @At("HEAD"), cancellable = true)
	private void potentClient$replaceEffects(CallbackInfo info) {
		if (Effects.replacesIcons()) {
			info.cancel();
		}
	}

	@Inject(method = "extractEffects", at = @At("RETURN"))
	private void potentClient$timers(GuiGraphicsExtractor graphics, CallbackInfo info) {
		if (Features.EFFECT_TIMERS.isOn() && !Effects.replacesIcons()) {
			Features.EFFECT_TIMERS.draw(graphics);
		}
	}

	@Inject(method = "extractCrosshair", at = @At("HEAD"), cancellable = true)
	private void potentClient$hideCrosshair(CallbackInfo info) {
		if (Features.DEBUG_SCREEN.hidesCrosshair()) {
			info.cancel();
		}
	}

	@ModifyExpressionValue(method = "extractCrosshair", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/CameraType;isFirstPerson()Z"))
	private boolean potentClient$crosshairInThirdPerson(boolean first) {
		return first || Features.CROSSHAIR.isOn() && Features.CROSSHAIR.isInThirdPerson();
	}

	@WrapOperation(method = "extractCrosshair", at = @At(value = "INVOKE", ordinal = 0,
			target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;blitSprite(Lnet/minecraft/client/gui/GuiPipeline;Lnet/minecraft/resources/Identifier;IIII)V"))
	private void potentClient$crosshair(GuiGraphicsExtractor graphics, GuiPipeline pipeline, Identifier sprite, int x, int y, int width, int height,
			Operation<Void> original) {
		if (Features.CROSSHAIR.isOn()) {
			Features.CROSSHAIR.draw(graphics);
		} else {
			original.call(graphics, pipeline, sprite, x, y, width, height);
		}
	}

	@WrapMethod(method = "displayScoreboardSidebar")
	private void potentClient$scoreboard(GuiGraphicsExtractor graphics, Objective objective, Operation<Void> original) {
		if (Features.DEBUG_SCREEN.hidesScoreboard()) {
			return;
		}
		if (Features.SCOREBOARD.isOn()) {
			Features.SCOREBOARD.draw(graphics, () -> original.call(graphics, objective));
		} else {
			original.call(graphics, objective);
		}
	}

	@ModifyExpressionValue(method = "displayScoreboardSidebar", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/scores/Objective;numberFormatOrDefault(Lnet/minecraft/network/chat/numbers/NumberFormat;)Lnet/minecraft/network/chat/numbers/NumberFormat;"))
	private NumberFormat potentClient$scores(NumberFormat format) {
		return Features.SCOREBOARD.isOn() && !Features.SCOREBOARD.hasNumbers() ? BlankFormat.INSTANCE : format;
	}

	@ModifyExpressionValue(method = "displayScoreboardSidebar", at = @At(value = "INVOKE", ordinal = 0,
			target = "Lnet/minecraft/client/Options;getBackgroundColor(F)I"))
	private int potentClient$scoreboardBackground(int color) {
		return Features.SCOREBOARD.isOn() ? Features.SCOREBOARD.background(false) : color;
	}

	@ModifyExpressionValue(method = "displayScoreboardSidebar", at = @At(value = "INVOKE", ordinal = 1,
			target = "Lnet/minecraft/client/Options;getBackgroundColor(F)I"))
	private int potentClient$scoreboardTitle(int color) {
		return Features.SCOREBOARD.isOn() ? Features.SCOREBOARD.background(true) : color;
	}

	@WrapMethod(method = "extractTitle")
	private void potentClient$title(GuiGraphicsExtractor graphics, Operation<Void> original) {
		if (Features.TITLES.isOn()) {
			Features.TITLES.draw(graphics, () -> original.call(graphics));
		} else {
			original.call(graphics);
		}
	}

	@WrapMethod(method = "extractOverlayMessage")
	private void potentClient$message(GuiGraphicsExtractor graphics, Operation<Void> original) {
		if (Features.TITLES.isOn()) {
			Features.TITLES.drawMessage(graphics, () -> original.call(graphics));
		} else {
			original.call(graphics);
		}
	}

	@Inject(method = "extractTextureOverlay", at = @At("HEAD"), cancellable = true)
	private void potentClient$overlay(GuiGraphicsExtractor graphics, Identifier texture, float alpha, CallbackInfo info) {
		if (Features.OVERLAYS.isOn() && Features.OVERLAYS.hides(texture.getPath())) {
			info.cancel();
		}
	}

	@Inject(method = "extractPortalOverlay", at = @At("HEAD"), cancellable = true)
	private void potentClient$portal(CallbackInfo info) {
		if (Features.OVERLAYS.isOn() && Features.OVERLAYS.hidesPortal()) {
			info.cancel();
		}
	}

	@Inject(method = "extractConfusionOverlay", at = @At("HEAD"), cancellable = true)
	private void potentClient$nausea(CallbackInfo info) {
		if (Features.OVERLAYS.isOn() && Features.OVERLAYS.hidesNausea()) {
			info.cancel();
		}
	}

	@Inject(method = "extractCameraOverlays", at = @At("RETURN"))
	private void potentClient$lowHealth(GuiGraphicsExtractor graphics, CallbackInfo info) {
		if (Features.LOW_HEALTH.isOn()) {
			Features.LOW_HEALTH.draw(graphics);
		}
	}
}
