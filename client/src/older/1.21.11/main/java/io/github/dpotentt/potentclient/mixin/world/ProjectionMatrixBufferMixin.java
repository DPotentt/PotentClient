package io.github.dpotentt.potentclient.mixin.world;

import com.mojang.blaze3d.buffers.GpuBufferSlice;
import io.github.dpotentt.potentclient.terrain.View;
import net.minecraft.client.renderer.PerspectiveProjectionMatrixBuffer;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Tells which matrix the graphics card gets, so that nobody has to guess what will be in the picture. */
@Mixin(PerspectiveProjectionMatrixBuffer.class)
abstract class ProjectionMatrixBufferMixin {
	@Inject(method = "getBuffer", at = @At("RETURN"))
	private void noteMatrix(Matrix4f matrix, CallbackInfoReturnable<GpuBufferSlice> info) {
		View.note(matrix, info.getReturnValue());
	}
}
