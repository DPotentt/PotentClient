package io.github.dpotentt.potentclient.gametest.mixin;

import io.github.dpotentt.potentclient.gametest.Scenes;
//? if >=26.4
import net.minecraft.client.resources.model.sprite.AtlasManager;
//? else
//- import net.minecraft.client.renderer.texture.TextureManager;
//? end
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Stops the animations of water, fire and everything else, so that two games can be compared. */
//? if >=26.4
@Mixin(AtlasManager.class)
//? else
//- @Mixin(TextureManager.class)
//? end
abstract class AtlasManagerMixin {
	@Inject(method = "tick", at = @At("HEAD"), cancellable = true)
	private void hold(CallbackInfo info) {
		if (Scenes.holdsTextures()) {
			info.cancel();
		}
	}
}
