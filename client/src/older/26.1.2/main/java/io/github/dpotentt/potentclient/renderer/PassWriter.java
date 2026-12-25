package io.github.dpotentt.potentclient.renderer;

import java.nio.ByteBuffer;
import java.util.OptionalDouble;
import org.joml.Vector4fc;
import org.jspecify.annotations.Nullable;

/** Notes down into which pictures the game draws next, and what happens with them. These versions always keep what is drawn. */
final class PassWriter {
	private static final int UNUSED = -1;
	static final ByteBuffer NO_NAME = ByteBuffer.allocateDirect(0);

	private PassWriter() {
	}

	/**
	 * @param clearColor null if the picture stays
	 * @param depth      0 if there is none
	 */
	static void write(Commands out, ByteBuffer name, int x, int y, int width, int height, long color, @Nullable Vector4fc clearColor, long depth,
			OptionalDouble clearDepth) {
		int attachments = depth == 0 ? 1 : 2;
		out.beginPass(1 + attachments * 9 + 3 + 1 + 2, x, y, width, height, name);
		out.word(attachments);
		out.attachment(color, clearColor == null, true, clearColor != null, clearColor, 0, 0);
		if (depth != 0) {
			out.attachment(depth, clearDepth.isEmpty(), true, clearDepth.isPresent(), null, (float) clearDepth.orElse(0), 0);
		}
		// Everything is drawn in one part, nothing that was drawn before is read in it, and there is one picture with colours.
		out.word(1);
		out.word(0);
		out.word(1);
		out.word(0);
		out.word(depth == 0 ? UNUSED : 1);
		out.passName(name);
	}
}
