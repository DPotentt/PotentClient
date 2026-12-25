//? file >=26.1
package io.github.dpotentt.potentclient.mixin.world;

import io.github.dpotentt.potentclient.terrain.SectionBuffer;
import java.util.Map;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The large buffers of the terrain know what they are for. */
@Mixin(SectionRenderDispatcher.class)
abstract class SectionRenderDispatcherMixin {
	@Shadow
	@Final
	private Map<ChunkSectionLayer, SectionRenderDispatcher.SectionUberBuffers> chunkUberBuffers;

	@Inject(method = "<init>", at = @At("RETURN"))
	private void nameBuffers(CallbackInfo info) {
		this.chunkUberBuffers.forEach((layer, buffers) -> SectionBuffer.name(layer, buffers.vertexBuffer(), buffers.indexBuffer()));
	}
}
