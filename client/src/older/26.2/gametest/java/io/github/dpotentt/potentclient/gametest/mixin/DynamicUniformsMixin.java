package io.github.dpotentt.potentclient.gametest.mixin;

import com.mojang.blaze3d.buffers.GpuBufferSlice;
import io.github.dpotentt.potentclient.terrain.ViewLists;
import net.minecraft.client.renderer.DynamicUniforms;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Remembers what the game tells the graphics card about the sections that it draws. */
@Mixin(DynamicUniforms.class)
abstract class DynamicUniformsMixin {
	@Inject(method = "writeChunkSections", at = @At("HEAD"))
	private void remember(DynamicUniforms.ChunkSectionInfo[] infos, CallbackInfoReturnable<GpuBufferSlice[]> info) {
		ViewLists.told = infos;
	}
}
