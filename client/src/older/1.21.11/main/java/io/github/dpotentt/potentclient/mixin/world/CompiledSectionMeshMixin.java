package io.github.dpotentt.potentclient.mixin.world;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import io.github.dpotentt.potentclient.terrain.SectionNotes;
import io.github.dpotentt.potentclient.terrain.SectionSheet;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.CompiledSectionMesh;
import net.minecraft.client.renderer.chunk.SectionBuffers;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.client.renderer.chunk.TranslucencyPointOfView;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Between making a section of the world and sending it to the graphics card, its faces are put into groups and measured. In this version,
 * each section has buffers of its own, and it notes them down as well.
 */
@Mixin(CompiledSectionMesh.class)
abstract class CompiledSectionMeshMixin implements SectionNotes {
	@Unique
	private SectionSheet potent$sheet;

	@Shadow
	public abstract @Nullable SectionBuffers getBuffers(ChunkSectionLayer layer);

	@Inject(method = "<init>", at = @At("RETURN"))
	private void noteDown(TranslucencyPointOfView view, SectionCompiler.Results results, CallbackInfo info) {
		this.potent$sheet = new SectionSheet(results.renderedLayers);
	}

	@Override
	public SectionSheet potent$sheet() {
		return this.potent$sheet;
	}

	@Inject(method = "uploadMeshLayer", at = @At("RETURN"))
	private void noteBuffers(ChunkSectionLayer layer, MeshData mesh, long section, CallbackInfo info) {
		this.potent$note(layer);
	}

	@Inject(method = "uploadLayerIndexBuffer", at = @At("RETURN"))
	private void noteOrder(ChunkSectionLayer layer, ByteBufferBuilder.Result order, long section, CallbackInfo info) {
		this.potent$note(layer);
	}

	@Inject(method = "close", at = @At("HEAD"))
	private void crossOut(CallbackInfo info) {
		for (int list = 0; list < 2 * SectionSheet.LAYERS; list++) {
			this.potent$sheet.place(list, null, 0);
		}
	}

	@Unique
	private void potent$note(ChunkSectionLayer layer) {
		SectionBuffers buffers = this.getBuffers(layer);
		if (buffers != null) {
			GpuBuffer order = buffers.getIndexBuffer();
			this.potent$sheet.place(layer.ordinal(), buffers.getVertexBuffer(), 0);
			this.potent$sheet.place(SectionSheet.LAYERS + layer.ordinal(), order, 0);
		}
	}
}
