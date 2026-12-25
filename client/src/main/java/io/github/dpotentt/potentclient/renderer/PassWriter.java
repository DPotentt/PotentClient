package io.github.dpotentt.potentclient.renderer;

import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.api.pipeline.RenderPassLayout;
import it.unimi.dsi.fastutil.bytes.ByteList;
import java.nio.ByteBuffer;

/** Notes down into which pictures the game draws next, and what happens with them. */
final class PassWriter {
	private PassWriter() {
	}

	static void write(Commands out, RenderPassDescriptor pass, ByteBuffer name) {
		RenderPassLayout layout = pass.layout();
		int words = 3 + pass.attachments().size() * 9;
		for (RenderPassLayout.Subpass subpass : layout.subpasses()) {
			words += 3 + subpass.inputAttachments().size() + subpass.colorAttachments().size();
		}
		RenderPass.RenderArea area = pass.renderArea();
		out.beginPass(words, area.x(), area.y(), area.width(), area.height(), name);
		out.word(pass.attachments().size());
		for (RenderPassDescriptor.Attachment attachment : pass.attachments()) {
			long view = WgpuTextureView.handleOf(attachment.textureView());
			RenderPassDescriptor.Attachment.ClearValue clear = attachment.clearValue();
			if (clear == null) {
				out.attachment(view, attachment.load(), attachment.store(), false, null, 0, 0);
			} else {
				out.attachment(view, attachment.load(), attachment.store(), true, clear.color(), clear.depth(), Byte.toUnsignedInt(clear.stencil()));
			}
		}
		out.word(layout.subpasses().size());
		for (RenderPassLayout.Subpass subpass : layout.subpasses()) {
			numbers(out, subpass.inputAttachments());
			numbers(out, subpass.colorAttachments());
			out.word(subpass.depthStencilAttachment());
		}
		out.passName(name);
	}

	private static void numbers(Commands out, ByteList numbers) {
		out.word(numbers.size());
		for (int i = 0; i < numbers.size(); i++) {
			out.word(numbers.getByte(i));
		}
	}
}
