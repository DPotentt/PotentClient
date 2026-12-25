//? file >=26.3
package io.github.dpotentt.potentclient.gametest.mixin;

import java.nio.file.Path;

import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.frontend.FrontendGpuDevice;

import io.github.dpotentt.potentclient.renderer.PipelineRecorder;

import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

//? file >=26.4
/** Keeps a copy of every pipeline that the game asks for, when the game was started with -Dpotent.record-pipelines=folder. */
@Mixin(FrontendGpuDevice.class)
abstract class PipelineRecorderMixin {
	@Unique
	private static final @Nullable String RECORD_TO = System.getProperty("potent.record-pipelines");

	@Inject(method = "compilePipeline", at = @At("HEAD"))
	private void record(final CompiledRenderPipeline.CreateInfo pipeline, final CallbackInfoReturnable<CompiledRenderPipeline.Pending> info) {
		if (RECORD_TO != null) {
			PipelineRecorder.record(Path.of(RECORD_TO), pipeline);
		}
	}
}
