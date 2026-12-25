//? file >=26.4
package io.github.dpotentt.potentclient.gametest.mixin;

import net.minecraft.client.gui.Hud;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The tests play the demo, which tells how much time is left. That has no place in the pictures for the website. */
@Mixin(Hud.class)
abstract class DemoTimeMixin {
	@Inject(method = "extractDemoOverlay", at = @At("HEAD"), cancellable = true)
	private void leaveOut(CallbackInfo info) {
		if (System.getProperty("potent.tests", "").contains("SitePictures")) {
			info.cancel();
		}
	}
}
