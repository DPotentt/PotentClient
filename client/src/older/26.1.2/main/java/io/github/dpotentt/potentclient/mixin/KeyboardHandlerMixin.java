package io.github.dpotentt.potentclient.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.dpotentt.potentclient.ui.hub.Hub;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Slice;

/** Keys for the whole game, such as the one for screenshots, wait while another key is chosen or something is typed. */
@Mixin(KeyboardHandler.class)
abstract class KeyboardHandlerMixin {
	@WrapOperation(method = "keyPress",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/KeyMapping;matches(Lnet/minecraft/client/input/KeyEvent;)Z"),
			slice = @Slice(to = @At(value = "INVOKE", target = "Lnet/minecraft/client/input/KeyEvent;hasControlDownWithQuirk()Z", ordinal = 0)))
	private boolean letTheHubHaveIt(KeyMapping key, KeyEvent event, Operation<Boolean> matches) {
		return !(Minecraft.getInstance().screen instanceof Hub hub && hub.isInputCaptured()) && matches.call(key, event);
	}
}
