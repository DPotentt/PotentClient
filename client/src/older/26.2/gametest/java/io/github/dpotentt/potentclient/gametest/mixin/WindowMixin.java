package io.github.dpotentt.potentclient.gametest.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.Window;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** OpenGL without a window needs another way to begin. */
@Mixin(Window.class)
abstract class WindowMixin {
	//? if >=26.1
	@WrapOperation(method = "createGlfwWindow", at = @At(value = "INVOKE", target = "Lorg/lwjgl/glfw/GLFW;glfwCreateWindow(IILjava/lang/CharSequence;JJ)J"))
	private static long withoutWindow(int width, int height, CharSequence title, long monitor, long share, Operation<Long> create) {
	//? else
	//- @WrapOperation(method = "<init>", at = @At(value = "INVOKE", target = "Lorg/lwjgl/glfw/GLFW;glfwCreateWindow(IILjava/lang/CharSequence;JJ)J"))
	//- private long withoutWindow(int width, int height, CharSequence title, long monitor, long share, Operation<Long> create) {
	//? end
		if (Boolean.getBoolean("potent.windowless")) {
			GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_CREATION_API, GLFW.GLFW_EGL_CONTEXT_API);
		}
		return create.call(width, height, title, monitor, share);
	}
}
