package io.github.dpotentt.potentclient.mixin.world;

import com.llamalad7.mixinextras.sugar.Local;
import io.github.dpotentt.potentclient.terrain.HiddenSections;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

//? file >=26.3
/** Tells our renderer where the world begins and ends among everything else that is drawn. */
@Mixin(ChunkSectionsToRender.class)
abstract class ChunkSectionsToRenderMixin {
	@Inject(method = "renderLayers", at = @At("HEAD"))
	private void beginLayers(CallbackInfo info, @Local(argsOnly = true) ChunkSectionLayer[] layers) {
		HiddenSections.beginLayers((ChunkSectionsToRender) (Object) this, layers);
	}

	@Inject(method = "renderLayers", at = @At("RETURN"))
	private void endLayers(CallbackInfo info) {
		HiddenSections.endLayers((ChunkSectionsToRender) (Object) this);
	}
}
