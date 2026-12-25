package io.github.dpotentt.potentclient.mixin.feature;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.dpotentt.potentclient.hud.elements.Presses;
import io.github.dpotentt.potentclient.modules.Modules;
import net.minecraft.client.KeyMapping;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Called for every key and every mouse button that goes down while playing. */
@Mixin(KeyMapping.class)
abstract class KeyMappingMixin {
	@Inject(method = "click", at = @At("HEAD"))
	private static void potentClient$count(InputConstants.Key key, CallbackInfo info) {
		Presses.down(key);
		Modules.pressed(key);
	}
}
