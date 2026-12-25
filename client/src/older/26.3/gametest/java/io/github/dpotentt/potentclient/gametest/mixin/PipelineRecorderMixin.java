//? file >=26.3
package io.github.dpotentt.potentclient.gametest.mixin;

import com.mojang.renderpearl.backend.api.BackendRenderPipeline;
import com.mojang.renderpearl.frontend.shaders.PipelineBuilder;
import io.github.dpotentt.potentclient.renderer.PipelineRecorder;
import java.nio.file.Path;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Keeps a copy of every pipeline that the game asks for, when the game was started with -Dpotent.record-pipelines=folder. */
@Mixin(PipelineBuilder.class)
abstract class PipelineRecorderMixin {
	@Unique
	private static final @Nullable String RECORD_TO = System.getProperty("potent.record-pipelines");

	@Inject(method = "generateBackendCreateInfo", at = @At("RETURN"))
	private void record(CallbackInfoReturnable<BackendRenderPipeline.CreateInfo> info) {
		if (RECORD_TO != null && info.getReturnValue() != null) {
			PipelineRecorder.record(Path.of(RECORD_TO), info.getReturnValue());
		}
	}
}
