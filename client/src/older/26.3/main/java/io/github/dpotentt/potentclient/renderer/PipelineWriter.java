package io.github.dpotentt.potentclient.renderer;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.BlendEquation;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.backend.api.BackendRenderPipeline.CreateInfo;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Describes a pipeline (shaders and everything the graphics card needs to know to draw with them) for Rust.
 * The reading side is {@code renderer/core/src/pipeline/description.rs}. Game constants travel as their position
 * in Mojang's enums; {@code ConstantsTest} fails when a Minecraft version changes one of them.
 */
public final class PipelineWriter {
	/** Goes up when the order below changes, so that a mod and a library of different ages notice. */
	static final int FORMAT = 2;

	private static final int NOTHING = -1;

	private PipelineWriter() {
	}

	static PacketWriter write(CreateInfo pipeline) {
		int size = 1024;
		for (CreateInfo.Shader shader : pipeline.shaders()) {
			size += shader.module().spv().remaining();
		}
		PacketWriter out = new PacketWriter(size);
		out.number(FORMAT).text(pipeline.name());

		out.number(pipeline.shaders().size());
		for (CreateInfo.Shader shader : pipeline.shaders()) {
			out.number(shader.module().type().ordinal()).text(shader.name()).text(shader.entryPoint()).data(shader.module().spv());
		}
		out.number(pipeline.vertexBuffers().size());
		for (CreateInfo.VertexBuffer buffer : pipeline.vertexBuffers()) {
			out.number(buffer.bufferSlot()).number(buffer.stride()).number(buffer.stepRate());
		}
		out.number(pipeline.attribBindings().size());
		for (CreateInfo.AttribBinding attribute : pipeline.attribBindings()) {
			out.number(attribute.bufferSlot()).number(attribute.location()).number(attribute.offset()).number(attribute.format().ordinal());
		}
		// The place in the list is the binding.
		List<BindGroupLayout.UniformDescription> uniforms = pipeline.uniforms();
		out.number(uniforms.size());
		for (int binding = 0; binding < uniforms.size(); binding++) {
			BindGroupLayout.UniformDescription uniform = uniforms.get(binding);
			out.number(binding).number(uniform.type().ordinal()).number(position(uniform.gpuFormat())).text(uniform.name());
		}
		out.number(pipeline.pushConstantsSize());

		depth(out, pipeline.depthStencilState());
		out.number(pipeline.polygonMode().ordinal()).flag(pipeline.cull()).number(pipeline.primitiveTopology().ordinal());
		out.number(pipeline.colorTargetStates().size());
		for (ColorTargetState target : pipeline.colorTargetStates()) {
			color(out, target);
		}
		out.number(pipeline.colorTargetStates().size());
		for (ColorTargetState target : pipeline.colorTargetStates()) {
			out.number(target == null ? NOTHING : target.format().ordinal());
		}
		// A pipeline doesn't know whether there will be depth where it draws.
		out.number(GpuFormat.D32_FLOAT.ordinal()).flag(true);
		return out;
	}

	private static void depth(PacketWriter out, @Nullable DepthStencilState depth) {
		out.flag(depth != null);
		if (depth != null) {
			out.number(depth.depthTest().ordinal()).flag(depth.writeDepth());
			out.decimal(depth.depthBiasScaleFactor()).decimal(depth.depthBiasConstant());
			// No stencil.
			out.flag(false);
		}
	}

	private static void color(PacketWriter out, @Nullable ColorTargetState target) {
		out.flag(target != null);
		if (target == null) {
			return;
		}
		BlendFunction blend = target.blendFunction().orElse(null);
		out.number(target.writeMask()).flag(blend != null);
		if (blend != null) {
			equation(out, blend.color());
			equation(out, blend.alpha());
		}
	}

	private static void equation(PacketWriter out, BlendEquation equation) {
		out.number(equation.sourceFactor().ordinal()).number(equation.destFactor().ordinal()).number(equation.op().ordinal());
	}

	private static int position(@Nullable GpuFormat format) {
		return format == null ? NOTHING : format.ordinal();
	}
}
