package io.github.dpotentt.potentclient.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.Window;
import io.github.dpotentt.potentclient.renderer.WgpuBackend;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The window belongs to OpenGL, unless our renderer draws into it. */
@Mixin(Window.class)
abstract class OwnWindowMixin {
	@WrapOperation(method = "<init>", at = @At(value = "INVOKE", target = "Lorg/lwjgl/glfw/GLFW;glfwCreateWindow(IILjava/lang/CharSequence;JJ)J", remap = false))
	private long prepareWindow(int width, int height, CharSequence title, long monitor, long share, Operation<Long> original) {
		WgpuBackend.prepareWindow();
		return original.call(width, height, title, monitor, share);
	}

	@WrapOperation(method = "updateVsync", at = @At(value = "INVOKE", target = "Lorg/lwjgl/glfw/GLFW;glfwSwapInterval(I)V", remap = false))
	private void setVsync(int interval, Operation<Void> original) {
		if (!WgpuBackend.setVsync(interval != 0)) {
			original.call(interval);
		}
	}
}
