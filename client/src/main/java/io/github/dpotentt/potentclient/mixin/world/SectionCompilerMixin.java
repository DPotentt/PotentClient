package io.github.dpotentt.potentclient.mixin.world;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.VertexSorting;
import io.github.dpotentt.potentclient.terrain.Mesher;
import net.minecraft.client.color.block.BlockColors;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.block.FluidStateModelSet;
//? if <=26.1.2
//- import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
//? end
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.core.SectionPos;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Sections of the world are made in Rust, unless only the game can do it. */
@Mixin(SectionCompiler.class)
abstract class SectionCompilerMixin {
	@Unique
	private @Nullable Mesher potent$mesher;

	@Inject(method = "<init>", at = @At("RETURN"))
	private void openMesher(boolean softShadows, boolean cutoutLeaves, BlockStateModelSet models, FluidStateModelSet fluidModels,
			//? if >=26.2
			BlockColors colours, CallbackInfo info) {
			//? else
			//- BlockColors colours, BlockEntityRenderDispatcher blockEntities, CallbackInfo info) {
			//? end
		this.potent$mesher = Mesher.isEnabled() ? new Mesher(softShadows, cutoutLeaves, models, fluidModels, colours) : null;
	}

	@WrapMethod(method = "compile")
	private SectionCompiler.Results compileInRust(SectionPos section, RenderSectionRegion region, VertexSorting sorting,
			SectionBufferBuilderPack builders, Operation<SectionCompiler.Results> original) {
		return Mesher.compile(this.potent$mesher, section, region, sorting, builders, () -> original.call(section, region, sorting, builders));
	}
}
