package io.github.dpotentt.potentclient.flight.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
//? if >=26.2
import net.minecraft.client.Minecraft;
//? end
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Without a window, the library takes the largest height that is allowed for the one that is wanted, and draws 15 times as many pixels. */
//? if >=26.2
@Mixin(Minecraft.class)
//? else
//- @Mixin(targets = "com.mojang.blaze3d.opengl.GlDevice")
//? end
abstract class WindowLimitsMixin {
	@WrapOperation(method = "<init>", at = @At(value = "INVOKE", target = "Lorg/lwjgl/glfw/GLFW;glfwSetWindowSizeLimits(JIIII)V"))
	private void withoutWindow(long window, int minimalWidth, int minimalHeight, int width, int height, Operation<Void> limit) {
		if (!Boolean.getBoolean("potent.windowless")) {
			limit.call(window, minimalWidth, minimalHeight, width, height);
		}
	}
}
