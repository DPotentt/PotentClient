package io.github.dpotentt.potentclient.mixin.feature;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import io.github.dpotentt.potentclient.feature.Features;
import io.github.dpotentt.potentclient.features.Movement;
import net.minecraft.client.player.KeyboardInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The keys that make the player move. The game asks for them in the order forward, back, left, right, jump, sneak, sprint. */
@Mixin(KeyboardInput.class)
abstract class KeyboardInputMixin {
	private static final String IS_DOWN = "Lnet/minecraft/client/KeyMapping;isDown()Z";

	@ModifyExpressionValue(method = "tick", at = @At(value = "INVOKE", target = IS_DOWN, ordinal = 0))
	private boolean potentClient$forward(boolean down) {
		return down || Features.WALK.isWanted(Movement.Walk.Way.FORWARD);
	}

	@ModifyExpressionValue(method = "tick", at = @At(value = "INVOKE", target = IS_DOWN, ordinal = 1))
	private boolean potentClient$back(boolean down) {
		return down || Features.WALK.isWanted(Movement.Walk.Way.BACK);
	}

	@ModifyExpressionValue(method = "tick", at = @At(value = "INVOKE", target = IS_DOWN, ordinal = 2))
	private boolean potentClient$left(boolean down) {
		return down || Features.WALK.isWanted(Movement.Walk.Way.LEFT);
	}

	@ModifyExpressionValue(method = "tick", at = @At(value = "INVOKE", target = IS_DOWN, ordinal = 3))
	private boolean potentClient$right(boolean down) {
		return down || Features.WALK.isWanted(Movement.Walk.Way.RIGHT);
	}

	@ModifyExpressionValue(method = "tick", at = @At(value = "INVOKE", target = IS_DOWN, ordinal = 5))
	private boolean potentClient$sneak(boolean down) {
		return Features.SNEAK.isWanted(down);
	}

	@ModifyExpressionValue(method = "tick", at = @At(value = "INVOKE", target = IS_DOWN, ordinal = 6))
	private boolean potentClient$sprint(boolean down) {
		return down || Features.SPRINT.isWanted();
	}
}
