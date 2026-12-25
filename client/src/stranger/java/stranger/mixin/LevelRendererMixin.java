package stranger.mixin;

import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Wants to have a look at the lists of what is drawn, and has to be asked in every frame. */
@Mixin(LevelRenderer.class)
abstract class LevelRendererMixin {
	@Unique
	private boolean stranger$wasAsked;

	@Inject(method = "prepareChunkRendersIndirect", at = @At("RETURN"))
	private void look(CallbackInfoReturnable<ChunkSectionsToRender> info) {
		if (!this.stranger$wasAsked) {
			this.stranger$wasAsked = true;
			LoggerFactory.getLogger("Stranger").info("The stranger has seen what is drawn");
		}
	}
}
