package io.github.dpotentt.potentclient.renderer;

import com.mojang.blaze3d.textures.TextureFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;

/**
 * The formats of pixels and corners as positions in Mojang's list of them, which only newer versions have. It's in {@code renderer/constants.json}.
 */
final class Formats {
	private static final int R8_UNORM = 0, RGBA8_UNORM = 6, RGBA8_SNORM = 7, R8_SINT = 17, D32_FLOAT = 51;

	private Formats() {
	}

	static int of(TextureFormat format) {
		return switch (format) {
			case RGBA8 -> RGBA8_UNORM;
			case RED8 -> R8_UNORM;
			case RED8I -> R8_SINT;
			case DEPTH32 -> D32_FLOAT;
		};
	}

	/** @throws IllegalArgumentException if graphics cards can't read this */
	static int of(VertexFormatElement element) {
		int count = element.count();
		return switch (element.type()) {
			// There is nothing with three bytes, but the game always leaves a fourth one free.
			case UBYTE -> element.normalized() ? RGBA8_UNORM : integers(16, count == 3 ? 4 : count);
			case BYTE -> element.normalized() ? RGBA8_SNORM : integers(17, count == 3 ? 4 : count);
			case USHORT -> element.normalized() ? integers(8, count) : integers(24, count);
			case SHORT -> element.normalized() ? integers(9, count) : integers(25, count);
			case UINT -> integers(32, count);
			case INT -> integers(33, count);
			case FLOAT -> 44 + count - 1;
		};
	}

	private static int integers(int one, int count) {
		return one + (count - 1) * 2;
	}
}
