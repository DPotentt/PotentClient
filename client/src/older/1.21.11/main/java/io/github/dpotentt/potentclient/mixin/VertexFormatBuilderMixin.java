package io.github.dpotentt.potentclient.mixin;

import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import io.github.dpotentt.potentclient.renderer.WgpuBackend;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * What belongs to a corner may begin at any byte with OpenGL, and the corners of lines make use of that. Our renderer only knows multiples
 * of four, so it leaves room. Newer versions of the game do the same.
 */
@Mixin(VertexFormat.Builder.class)
abstract class VertexFormatBuilderMixin {
	@Unique
	private static final int ALIGNMENT = 4;

	@Shadow
	private int offset;

	@Inject(method = "add", at = @At("HEAD"))
	private void leaveRoom(String name, VertexFormatElement element, CallbackInfoReturnable<VertexFormat.Builder> info) {
		this.potent$align();
	}

	@Inject(method = "build", at = @At("HEAD"))
	private void leaveRoomAtEnd(CallbackInfoReturnable<VertexFormat> info) {
		this.potent$align();
	}

	@Unique
	private void potent$align() {
		if (WgpuBackend.isWanted()) {
			this.offset = (this.offset + ALIGNMENT - 1) / ALIGNMENT * ALIGNMENT;
		}
	}
}
