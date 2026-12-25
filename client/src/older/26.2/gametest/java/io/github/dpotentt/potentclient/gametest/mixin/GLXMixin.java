package io.github.dpotentt.potentclient.gametest.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.GLX;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The library that opens windows here can pretend to, but only if it's asked in the program. */
@Mixin(GLX.class)
abstract class GLXMixin {
	@WrapOperation(method = "_initGlfw", at = @At(value = "INVOKE", target = "Lorg/lwjgl/glfw/GLFW;glfwInit()Z"))
	private static boolean withoutWindow(Operation<Boolean> init) {
		if (Boolean.getBoolean("potent.windowless")) {
			GLFW.glfwInitHint(GLFW.GLFW_PLATFORM, GLFW.GLFW_PLATFORM_NULL);
		}
		return init.call();
	}
}
