package io.github.dpotentt.potentclient.renderer;

import com.mojang.blaze3d.pipeline.BlendFunction;
//? if >=26.1
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.DepthStencilState;
//? else
//- import com.mojang.blaze3d.platform.DepthTestFunction;
//- import com.mojang.blaze3d.platform.LogicOp;
//? end
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.DestFactor;
import com.mojang.blaze3d.platform.SourceFactor;
import com.mojang.blaze3d.textures.TextureFormat;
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
	//? if <=1.21.11
	//- private static final int COLOURS = 0b0111, ALPHA = 0b1000;
	//? end
	/** Colours are added up. */
	private static final int ADD = 0;
	/** The only source factor that is no target factor. In newer versions, both are in one list, with this one at its place in the source factors. */
	private static final int SATURATE = SourceFactor.SRC_ALPHA_SATURATE.ordinal();

	private PipelineWriter() {
	}

	static PacketWriter write(RenderPipeline pipeline, ShaderLink link) {
		PacketWriter out = new PacketWriter(1024 + link.vertex.code().remaining() + link.fragment.code().remaining());
		out.number(FORMAT).text(pipeline.getLocation().toString());
		out.number(2);
		out.number(VERTEX).text(pipeline.getVertexShader().toString()).text("main").data(link.vertex.code());
		out.number(FRAGMENT).text(pipeline.getFragmentShader().toString()).text("main").data(link.fragment.code());
		vertices(out, pipeline.getVertexFormat());
		out.number(link.resources.size());
		for (int binding = 0; binding < link.resources.size(); binding++) {
			ShaderLink.Resource resource = link.resources.get(binding);
			out.number(binding).number(resource.kind().ordinal()).number(resource.format() == null ? NOTHING : Formats.of(resource.format())).text(resource.name());
		}
		// No push constants.
		out.number(0);
		//? if >=26.1
		depth(out, pipeline.getDepthStencilState());
		//? else
		//- depth(out, pipeline);
		//? end
		out.number(pipeline.getPolygonMode().ordinal()).flag(pipeline.isCull()).number(pipeline.getVertexFormatMode().ordinal());
		// Everything is drawn into one picture, and all of these have the same format.
		out.number(1);
		//? if >=26.1
		ColorTargetState target = pipeline.getColorTargetState();
		blend(out, target.writeMask(), target.blendFunction().orElse(null));
		//? else
		//- if (pipeline.getColorLogic() != LogicOp.NONE) {
		//- 	throw new IllegalArgumentException("It can't combine the bits of colours");
		//- }
		//- blend(out, (pipeline.isWriteColor() ? COLOURS : 0) | (pipeline.isWriteAlpha() ? ALPHA : 0), pipeline.getBlendFunction().orElse(null));
		//? end
		out.number(1);
		out.number(Formats.of(TextureFormat.RGBA8));
		// A pipeline doesn't know whether there will be depth where it draws.
		out.number(Formats.of(TextureFormat.DEPTH32)).flag(true);
		return out;
	}

	private static void vertices(PacketWriter out, VertexFormat format) {
		// The game has pictures that it draws without any corners.
		boolean isEmpty = format.getElements().isEmpty();
		out.number(isEmpty ? 0 : 1);
		if (!isEmpty) {
			out.number(0).number(format.getVertexSize()).number(0);
		}
		out.number(format.getElements().size());
		int location = 0;
		for (VertexFormatElement element : format.getElements()) {
			out.number(0).number(location++).number(format.getOffset(element)).number(Formats.of(element));
		}
	}

	//? if >=26.1
	private static void depth(PacketWriter out, @Nullable DepthStencilState depth) {
		out.flag(depth != null);
		if (depth != null) {
			out.number(depth.depthTest().ordinal()).flag(depth.writeDepth());
			out.decimal(depth.depthBiasScaleFactor()).decimal(depth.depthBiasConstant());
			// No stencil.
			out.flag(false);
		}
	}
	//? else
	//- private static void depth(PacketWriter out, RenderPipeline pipeline) {
	//- 	boolean isTested = pipeline.getDepthTestFunction() != DepthTestFunction.NO_DEPTH_TEST;
	//- 	// Without a test, OpenGL doesn't write the depth either.
	//- 	out.flag(isTested);
	//- 	if (isTested) {
	//- 		// The numbers are the places in CompareOp of newer versions.
	//- 		out.number(switch (pipeline.getDepthTestFunction()) {
	//- 			case NO_DEPTH_TEST -> 0;
	//- 			case LESS_DEPTH_TEST -> 1;
	//- 			case LEQUAL_DEPTH_TEST -> 2;
	//- 			case EQUAL_DEPTH_TEST -> 3;
	//- 			case GREATER_DEPTH_TEST -> 6;
	//- 		}).flag(pipeline.isWriteDepth());
	//- 		out.decimal(pipeline.getDepthBiasScaleFactor()).decimal(pipeline.getDepthBiasConstant());
	//- 		// No stencil.
	//- 		out.flag(false);
	//- 	}
	//- }
	//? end

	private static void blend(PacketWriter out, int colors, @Nullable BlendFunction blend) {
		out.flag(true).number(colors).flag(blend != null);
		if (blend != null) {
			out.number(blend.sourceColor().ordinal()).number(place(blend.destColor())).number(ADD);
			out.number(blend.sourceAlpha().ordinal()).number(place(blend.destAlpha())).number(ADD);
		}
	}

	private static int place(DestFactor factor) {
		return factor.ordinal() < SATURATE ? factor.ordinal() : factor.ordinal() + 1;
	}
}
