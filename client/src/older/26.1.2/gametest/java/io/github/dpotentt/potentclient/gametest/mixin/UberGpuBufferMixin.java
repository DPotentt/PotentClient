//? file >=26.1
package io.github.dpotentt.potentclient.gametest.mixin;

import com.mojang.blaze3d.vertex.UberGpuBuffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Usually the whole world fits into one buffer. For ListsTest it needs many of them, and the lists have to deal with that. */
@Mixin(UberGpuBuffer.class)
abstract class UberGpuBufferMixin {
	@ModifyArg(method = "<init>", index = 0, at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/UberGpuBuffer$UberGpuBufferHeap;<init>("
			+ "JLcom/mojang/blaze3d/systems/GpuDevice;ILjava/lang/String;)V"))
	private long beSmall(long size) {
		return System.getProperty("potent.tests", "").contains("ListsTest") ? size / 32 : size;
	}
}
