package io.github.dpotentt.potentclient.renderer;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.pipeline.BlendEquation;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline.CreateInfo;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.RenderPassLayout;
import com.mojang.renderpearl.api.pipeline.SpvModule;
import com.mojang.renderpearl.api.pipeline.StencilTest;
import org.jspecify.annotations.Nullable;

/**
 * Describes a pipeline (shaders and everything the graphics card needs to know to draw with them) for Rust.
 * The reading side is {@code renderer/core/src/pipeline/description.rs}. Game constants travel as their position
 * in Mojang's enums; {@code ConstantsTest} fails when a new Minecraft version changes one of them.
 */
public final class PipelineWriter {
	/** Goes up when the order below changes, so that a mod and a library of different ages notice. */
	static final int FORMAT = 2;

	private static final int NOTHING = -1;

	private PipelineWriter() {
	}

	static PacketWriter write(CreateInfo pipeline) {
		int size = 1024;
		for (SpvModule shader : pipeline.shaders()) {
			size += shader.spv().remaining();
		}
		PacketWriter out = new PacketWriter(size);
		out.number(FORMAT).text(pipeline.name());

		out.number(pipeline.shaders().size());
		for (SpvModule shader : pipeline.shaders()) {
			out.number(shader.type().ordinal()).text(shader.name()).text(shader.entryPoint()).data(shader.spv());
		}
		out.number(pipeline.vertexBuffers().size());
		for (CreateInfo.VertexBuffer buffer : pipeline.vertexBuffers()) {
			out.number(buffer.bufferSlot()).number(buffer.stride()).number(buffer.stepRate());
		}
		out.number(pipeline.attribBindings().size());
		for (CreateInfo.AttribBinding attribute : pipeline.attribBindings()) {
			out.number(attribute.bufferSlot()).number(attribute.location()).number(attribute.offset()).number(attribute.format().ordinal());
		}
		out.number(pipeline.uniforms().size());
		for (CreateInfo.Uniform uniform : pipeline.uniforms()) {
			out.number(uniform.binding()).number(uniform.type().ordinal()).number(position(uniform.gpuFormat())).text(uniform.name());
		}
		out.number(pipeline.pushConstantsSize());

		depth(out, pipeline.depthStencilState());
		out.number(pipeline.polygonMode().ordinal()).flag(pipeline.cull()).number(pipeline.primitiveTopology().ordinal());
		out.number(pipeline.colorTargetStates().size());
		for (ColorTargetState target : pipeline.colorTargetStates()) {
			color(out, target);
		}
		pass(out, pipeline.subpass());
		return out;
	}

	private static void depth(PacketWriter out, @Nullable DepthStencilState depth) {
		out.flag(depth != null);
		if (depth == null) {
			return;
		}
		out.number(depth.depthTest().ordinal()).flag(depth.writeDepth());
		out.decimal(depth.depthBiasScaleFactor()).decimal(depth.depthBiasConstant());
		StencilTest stencil = depth.stencilTest();
		out.flag(stencil != null);
		if (stencil != null) {
			face(out, stencil.front());
			face(out, stencil.back());
		}
	}

	private static void face(PacketWriter out, StencilTest.PerFace face) {
		out.number(face.fail().ordinal()).number(face.pass().ordinal()).number(face.depthFail().ordinal()).number(face.compare().ordinal());
		out.number(Byte.toUnsignedInt(face.compareMask())).number(Byte.toUnsignedInt(face.writeMask()));
		out.number(Byte.toUnsignedInt(face.reference()));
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

	/** The formats of the pictures that this pipeline draws into. */
	private static void pass(PacketWriter out, RenderPassLayout.Subpass pass) {
		RenderPassLayout layout = pass.renderPassLayout();
		out.number(pass.colorAttachments().size());
		for (int i = 0; i < pass.colorAttachments().size(); i++) {
			out.number(format(layout, pass.colorAttachments().getByte(i)));
		}
		// Never without depth if there may be some.
		out.number(format(layout, pass.depthStencilAttachment())).flag(false);
	}

	private static int format(RenderPassLayout layout, int attachment) {
		return attachment == RenderPassLayout.ATTACHMENT_UNUSED ? NOTHING : layout.attachmentFormats().get(attachment).ordinal();
	}

	private static int position(@Nullable GpuFormat format) {
		return format == null ? NOTHING : format.ordinal();
	}
}
