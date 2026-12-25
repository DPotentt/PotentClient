package io.github.dpotentt.potentclient.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.frontend.shaders.PipelineBuilder;
import io.github.dpotentt.potentclient.PotentClient;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Supplier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

//? file >=26.3
/** No shaders are begun when the game closes. */
@Mixin(PipelineBuilder.class)
abstract class PipelineBuilderMixin {
	@WrapOperation(method = "compilePipeline", at = @At(value = "INVOKE", target = "Ljava/util/concurrent/CompletableFuture;supplyAsync("
			+ "Ljava/util/function/Supplier;Ljava/util/concurrent/Executor;)Ljava/util/concurrent/CompletableFuture;"))
	private CompletableFuture<CompiledRenderPipeline.Pending> compileUnlessClosing(Supplier<CompiledRenderPipeline.Pending> work, Executor threads,
			Operation<CompletableFuture<CompiledRenderPipeline.Pending>> begin) {
		Supplier<CompiledRenderPipeline.Pending> guarded = () -> PotentClient.SHADERS.pass(work, CompiledRenderPipeline.Pending.NULL);
		return begin.call(guarded, threads);
	}
}
