package io.github.dpotentt.potentclient.gametest.mixin;

import io.github.dpotentt.potentclient.gametest.Scenes;
//? if >=26.1
import net.minecraft.client.renderer.LightmapRenderStateExtractor;
//? else
//- import net.minecraft.client.renderer.LightTexture;
//? end
import net.minecraft.util.RandomSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** The light of blocks flickers a bit by chance. How bright it is in a picture would depend on the time before it. */
//? if >=26.1
@Mixin(LightmapRenderStateExtractor.class)
//? else
//- @Mixin(LightTexture.class)
//? end
abstract class LightmapMixin {
	@Redirect(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/RandomSource;nextFloat()F"))
	private float dontFlicker(RandomSource random) {
		return Scenes.holdsRandomness() ? 0.5F : random.nextFloat();
	}
}
