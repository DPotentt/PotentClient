package io.github.dpotentt.potentclient.gametest.mixin;

import io.github.dpotentt.potentclient.gametest.Scenes;
import net.minecraft.world.level.block.CampfireBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Campfires smoke by chance, which would be at another moment in each game. */
@Mixin(CampfireBlock.class)
abstract class CampfireBlockMixin {
	@Inject(method = "makeParticles", at = @At("HEAD"), cancellable = true)
	private static void dontSmoke(CallbackInfo info) {
		if (Scenes.holdsRandomness()) {
			info.cancel();
		}
	}
}
