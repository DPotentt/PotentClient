package io.github.dpotentt.potentclient.mixin.feature;

import io.github.dpotentt.potentclient.feature.Features;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The mouse wheel, before the game does anything with it. */
@Mixin(MouseHandler.class)
abstract class MouseWheelMixin {
	@Shadow
	@Final
	private Minecraft minecraft;

	@Inject(method = "onScroll", at = @At("HEAD"), cancellable = true)
	private void potentClient$scroll(long window, double x, double y, CallbackInfo info) {
		if (window == this.minecraft.getWindow().handle() && Features.scroll(this.minecraft, y)) {
			info.cancel();
		}
	}
}
