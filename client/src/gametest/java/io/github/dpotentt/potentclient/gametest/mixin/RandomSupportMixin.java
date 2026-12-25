package io.github.dpotentt.potentclient.gametest.mixin;

import com.mojang.blaze3d.systems.RenderSystem;
import io.github.dpotentt.potentclient.gametest.Scenes;
import net.minecraft.world.level.levelgen.RandomSupport;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Gives what is drawn the same random numbers in every game, so that two games can be compared. */
@Mixin(RandomSupport.class)
abstract class RandomSupportMixin {
	@Inject(method = "generateUniqueSeed", at = @At("HEAD"), cancellable = true)
	private static void hold(CallbackInfoReturnable<Long> info) {
		if (Scenes.holdsRandomness() && RenderSystem.isOnRenderThread()) {
			info.setReturnValue(Scenes.nextSeed());
		}
	}
}
