package io.github.dpotentt.potentclient.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.opengl.GlDevice;
import com.mojang.blaze3d.shaders.ShaderSource;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderSystem;
import io.github.dpotentt.potentclient.renderer.WgpuBackend;
import org.jspecify.annotations.Nullable;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Where the game opens the graphics card, and shows what it has drawn. */
@Mixin(RenderSystem.class)
abstract class OwnDeviceMixin {
	@WrapOperation(method = "initRenderer", at = @At(value = "NEW", target = "com/mojang/blaze3d/opengl/GlDevice"))
	private static @Nullable GlDevice leaveOut(long window, int debugLevel, boolean isSynchronous, ShaderSource shaders, boolean useLabels,
			Operation<GlDevice> original) {
		return WgpuBackend.isUsed() ? null : original.call(window, debugLevel, isSynchronous, shaders, useLabels);
	}

	@WrapOperation(method = "initRenderer", at = @At(value = "FIELD", target = "Lcom/mojang/blaze3d/systems/RenderSystem;DEVICE:Lcom/mojang/blaze3d/systems/GpuDevice;",
			opcode = Opcodes.PUTSTATIC))
	private static void useOwn(GpuDevice device, Operation<Void> original, long window, int debugLevel, boolean isSynchronous, ShaderSource shaders,
			boolean useLabels) {
		original.call(WgpuBackend.isUsed() ? WgpuBackend.createDevice(window, shaders) : device);
	}

	@WrapOperation(method = "flipFrame", at = @At(value = "INVOKE", target = "Lorg/lwjgl/glfw/GLFW;glfwSwapBuffers(J)V", remap = false))
	private static void present(long window, Operation<Void> original) {
		if (!WgpuBackend.present()) {
			original.call(window);
		}
	}
}
