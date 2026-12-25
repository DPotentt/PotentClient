//? file >=26.1
package io.github.dpotentt.potentclient.gametest.mixin;

import com.mojang.blaze3d.vertex.UberGpuBuffer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Usually the whole world fits into one buffer. For ListsTest it needs many of them, and the lists have to deal with that. */
@Mixin(UberGpuBuffer.class)
abstract class UberGpuBufferMixin {
	@Shadow
	@Final
	@Mutable
	private int heapSize;

	@Inject(method = "<init>", at = @At("RETURN"))
	private void beSmall(CallbackInfo info) {
		if (System.getProperty("potent.tests", "").contains("ListsTest")) {
			this.heapSize /= 32;
		}
	}
}
