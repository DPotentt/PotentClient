package io.github.dpotentt.potentclient.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.pipeline.PipelineBuilder;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.ShaderSource;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.RenderPassLayout;
import io.github.dpotentt.potentclient.PotentClient;
import org.spongepowered.asm.mixin.Mixin;

//? file >=26.4
/** No shaders are begun when the game closes. */
@Mixin(PipelineBuilder.class)
abstract class PipelineBuilderMixin {
	@WrapMethod(method = "compilePipeline(Lcom/mojang/blaze3d/pipeline/RenderPipeline;Lcom/mojang/renderpearl/api/pipeline/RenderPassLayout$Subpass;"
			+ "Lcom/mojang/blaze3d/pipeline/ShaderSource;)Lcom/mojang/renderpearl/api/pipeline/CompiledRenderPipeline$Pending;")
	private CompiledRenderPipeline.Pending compileUnlessClosing(RenderPipeline pipeline, RenderPassLayout.Subpass subpass, ShaderSource source,
			Operation<CompiledRenderPipeline.Pending> compile) {
		return PotentClient.SHADERS.pass(() -> compile.call(pipeline, subpass, source), CompiledRenderPipeline.Pending.NULL);
	}
}
