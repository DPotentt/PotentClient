//? file <=1.21.11
package io.github.dpotentt.potentclient.mixin.feature;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import io.github.dpotentt.potentclient.feature.Features;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** How much of the world the player sees. The same method also says how the hand is seen, which stays as it is. */
@Mixin(GameRenderer.class)
abstract class OldZoomMixin {
	@ModifyReturnValue(method = "getFov", at = @At("RETURN"))
	private float potentClient$zoom(float angle, Camera camera, float partialTicks, boolean world) {
		return world ? Features.ZOOM.narrow(angle) : angle;
	}
}
