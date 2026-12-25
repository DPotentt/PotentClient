//? file >=26.1
package io.github.dpotentt.potentclient.mixin;

import com.mojang.blaze3d.systems.GpuBackend;
import io.github.dpotentt.potentclient.renderer.WgpuBackend;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** The list of renderers that the game tries, one after the other, until one of them works. */
@Mixin(Minecraft.class)
abstract class BackendsMixin {
	@ModifyVariable(method = "<init>", at = @At(value = "STORE", ordinal = 0), ordinal = 0)
	private GpuBackend[] withOwnRenderer(GpuBackend[] backends) {
		return WgpuBackend.inFrontOf(backends);
	}
}
