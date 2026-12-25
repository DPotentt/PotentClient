package io.github.dpotentt.potentclient.mixin.world;

import io.github.dpotentt.potentclient.terrain.SectionNotes;
import io.github.dpotentt.potentclient.terrain.SectionSheet;
import net.minecraft.client.renderer.chunk.CompiledSectionMesh;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.client.renderer.chunk.TranslucencyPointOfView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Between making a section of the world and sending it to the graphics card, its faces are put into groups and measured. */
@Mixin(CompiledSectionMesh.class)
abstract class CompiledSectionMeshMixin implements SectionNotes {
	@Unique
	private SectionSheet potent$sheet;

	@Inject(method = "<init>", at = @At("RETURN"))
	private void noteDown(TranslucencyPointOfView view, SectionCompiler.Results results, long started, CallbackInfo info) {
		this.potent$sheet = new SectionSheet(results.renderedLayers);
	}

	@Override
	public SectionSheet potent$sheet() {
		return this.potent$sheet;
	}
}
