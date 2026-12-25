package io.github.dpotentt.potentclient.renderer;

import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.pipeline.BlendEquation;
import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.DepthStencilState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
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
	private static final int VERTEX = 0, FRAGMENT = 1;

	private PipelineWriter() {
	}

	static PacketWriter write(RenderPipeline pipeline, ShaderLink link) {
		PacketWriter out = new PacketWriter(1024 + link.vertex.code().remaining() + link.fragment.code().remaining());
		out.number(FORMAT).text(pipeline.getLocation().toString());
		out.number(2);
		out.number(VERTEX).text(pipeline.getVertexShader().toString()).text("main").data(link.vertex.code());
		out.number(FRAGMENT).text(pipeline.getFragmentShader().toString()).text("main").data(link.fragment.code());
		vertices(out, pipeline.getVertexFormatBindings());
		out.number(link.resources.size());
		for (int binding = 0; binding < link.resources.size(); binding++) {
			ShaderLink.Resource resource = link.resources.get(binding);
			out.number(binding).number(resource.kind().ordinal()).number(position(resource.format())).text(resource.name());
		}
		// No push constants.
		out.number(0);
		depth(out, pipeline.getDepthStencilState());
		out.number(pipeline.getPolygonMode().ordinal()).flag(pipeline.isCull()).number(pipeline.getPrimitiveTopology().ordinal());
		@Nullable ColorTargetState[] targets = pipeline.getColorTargetStates();
		out.number(targets.length);
		for (ColorTargetState target : targets) {
			color(out, target);
		}
		out.number(targets.length);
		for (ColorTargetState target : targets) {
			out.number(target == null ? NOTHING : target.format().ordinal());
		}
		// A pipeline doesn't know whether there will be depth where it draws.
		out.number(GpuFormat.D32_FLOAT.ordinal()).flag(true);
		return out;
	}

	private static void vertices(PacketWriter out, @Nullable VertexFormat[] formats) {
		int buffers = 0, elements = 0;
		for (VertexFormat format : formats) {
			buffers += format == null ? 0 : 1;
			elements += format == null ? 0 : format.getElements().size();
		}
		out.number(buffers);
		for (int slot = 0; slot < formats.length; slot++) {
			VertexFormat format = formats[slot];
			if (format != null) {
				out.number(slot).number(format.getVertexSize()).number(format.getStepRate());
			}
		}
		out.number(elements);
		int location = 0;
		for (int slot = 0; slot < formats.length; slot++) {
			VertexFormat format = formats[slot];
			if (format != null) {
				for (VertexFormatElement element : format.getElements()) {
					out.number(slot).number(location++).number(element.offset()).number(element.format().ordinal());
				}
			}
		}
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
