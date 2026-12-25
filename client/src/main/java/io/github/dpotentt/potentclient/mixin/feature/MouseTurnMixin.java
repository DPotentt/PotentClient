package io.github.dpotentt.potentclient.mixin.feature;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.dpotentt.potentclient.feature.Features;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** What the mouse turns while the player zooms in or only looks around. */
@Mixin(MouseHandler.class)
abstract class MouseTurnMixin {
	@WrapOperation(method = "turnPlayer", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;turn(DD)V"))
	private void potentClient$turn(LocalPlayer player, double x, double y, Operation<Void> original) {
		double part = Features.ZOOM.slowed();
		if (Features.FREE_LOOK.hasTheMouse()) {
			Features.FREE_LOOK.turn(x * part, y * part);
		} else {
			original.call(player, x * part, y * part);
		}
	}

	@ModifyExpressionValue(method = "turnPlayer", at = @At(value = "FIELD", target = "Lnet/minecraft/client/Options;smoothCamera:Z"))
	private boolean potentClient$smooth(boolean smooth) {
		return smooth || Features.ZOOM.isLikeAFilm();
	}
}
