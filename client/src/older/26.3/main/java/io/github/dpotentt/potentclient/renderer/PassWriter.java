package io.github.dpotentt.potentclient.renderer;

import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import org.joml.Vector4fc;

/** Notes down into which pictures the game draws next, and what happens with them. These versions always keep what is drawn. */
final class PassWriter {
	private static final int UNUSED = -1;
	private static final ByteBuffer NO_NAME = ByteBuffer.allocateDirect(0);

	private PassWriter() {
	}

	static void write(Commands out, RenderPassDescriptor pass, ByteBuffer name) {
		List<RenderPassDescriptor.Attachment<Optional<Vector4fc>>> colors = pass.colorAttachments();
		RenderPassDescriptor.Attachment<OptionalDouble> depth = pass.depthAttachment();
		int used = 0;
		for (var color : colors) {
			used += color == null ? 0 : 1;
		}
		RenderPass.RenderArea area = pass.renderArea();
		begin(out, area.x(), area.y(), area.width(), area.height(), used + (depth == null ? 0 : 1), colors.size(), name);
		for (var color : colors) {
			if (color != null) {
				Vector4fc clear = color.clearValue().orElse(null);
				out.attachment(WgpuTextureView.handleOf(color.textureView()), clear == null, true, clear != null, clear, 0, 0);
			}
		}
		if (depth != null) {
			OptionalDouble clear = depth.clearValue();
			out.attachment(WgpuTextureView.handleOf(depth.textureView()), clear.isEmpty(), true, clear.isPresent(), null, (float) clear.orElse(0), 0);
		}
		parts(out, colors.size());
		int next = 0;
		for (var color : colors) {
			out.word(color == null ? UNUSED : next++);
		}
		out.word(depth == null ? UNUSED : next);
		out.passName(name);
	}

	/** A pass that does nothing but clear a part of two pictures. */
	static void clear(Commands out, long colorView, Vector4fc color, long depthView, float depth, int x, int y, int width, int height) {
		begin(out, x, y, width, height, 2, 1, NO_NAME);
		out.attachment(colorView, false, true, true, color, 0, 0);
		out.attachment(depthView, false, true, true, null, depth, 0);
		parts(out, 1);
		out.word(0);
		out.word(1);
		out.passName(NO_NAME);
	}

	private static void begin(Commands out, int x, int y, int width, int height, int attachments, int colors, ByteBuffer name) {
		out.beginPass(1 + attachments * 9 + 3 + colors + 2, x, y, width, height, name);
		out.word(attachments);
	}

	/** Everything is drawn in one part, and nothing that was drawn before is read in it. */
	private static void parts(Commands out, int colors) {
		out.word(1);
		out.word(0);
		out.word(colors);
	}
}
