package io.github.dpotentt.potentclient.renderer;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.lwjgl.system.MemoryUtil;

/**
 * A shader in the form that graphics cards take, SPIR-V. Here, the game's shaders call the things that they use only by their names, and
 * the compiler gives them any numbers. Before the shader is used, it gets the right ones.
 */
final class ShaderCode implements AutoCloseable {
	private static final int HEADER = 5;
	private static final int NAME = 5, ENTRY = 15, TYPE_IMAGE = 25, TYPE_SAMPLED_IMAGE = 27, TYPE_POINTER = 32, VARIABLE = 59, DECORATE = 71;
	private static final int LOCATION = 30, BINDING = 33;
	private static final int FROM_OUTSIDE = 0, INPUT = 1, BLOCK = 2, OUTPUT = 3;
	private static final int DIMENSION_BUFFER = 5;
	/** What does something with a variable. */
	private static final int CALL = 57, LOAD = 61, ACCESS = 65, ACCESS_INSIDE = 66;

	/** Something that the shader calls by a name. */
	static final class Named {
		private final IntBuffer words;
		/** Where its number is. */
		private final int place;
		/** Some of the game's shaders declare more than they need. */
		final boolean isUsed;

		private Named(IntBuffer words, int place, boolean isUsed) {
			this.words = words;
			this.place = place;
			this.isUsed = isUsed;
		}

		int number() {
			return this.words.get(this.place);
		}

		void setNumber(int number) {
			this.words.put(this.place, number);
		}
	}

	private final ByteBuffer code;
	final Map<String, Named> inputs = new LinkedHashMap<>();
	final Map<String, Named> outputs = new LinkedHashMap<>();
	final Map<String, Named> blocks = new LinkedHashMap<>();
	final Map<String, Named> textures = new LinkedHashMap<>();
	/** Buffers that a shader reads like a very long texture. */
	final Map<String, Named> texels = new LinkedHashMap<>();

	/** @param code is copied */
	ShaderCode(ByteBuffer code) {
		IntBuffer words = code.duplicate().order(ByteOrder.nativeOrder()).asIntBuffer();
		Set<Integer> used = used(words);
		this.code = MemoryUtil.memAlloc(code.remaining());
		IntBuffer own = this.code.order(ByteOrder.nativeOrder()).asIntBuffer();
		copy(words, own, used);
		this.code.limit(own.flip().limit() * Integer.BYTES);
		this.read(own, used);
	}

	/** The variables that the shader does something with. */
	private static Set<Integer> used(IntBuffer words) {
		Set<Integer> used = new HashSet<>();
		for (int at = HEADER; at < words.limit(); at += length(words, at)) {
			switch (words.get(at) & 0xFFFF) {
				case LOAD, ACCESS, ACCESS_INSIDE -> used.add(words.get(at + 3));
				case CALL -> {
					for (int argument = 4; argument < length(words, at); argument++) {
						used.add(words.get(at + argument));
					}
				}
				default -> { }
			}
		}
		return used;
	}

	/** Leaves out what a shader wants to have for each corner and then doesn't look at. The game doesn't always give it that. */
	private static void copy(IntBuffer from, IntBuffer to, Set<Integer> used) {
		Set<Integer> unused = new HashSet<>();
		for (int at = HEADER; at < from.limit(); at += length(from, at)) {
			if ((from.get(at) & 0xFFFF) == VARIABLE && from.get(at + 3) == INPUT && !used.contains(from.get(at + 2))) {
				unused.add(from.get(at + 2));
			}
		}
		to.put(from.slice(0, HEADER));
		for (int at = HEADER; at < from.limit(); at += length(from, at)) {
			int start = to.position(), length = length(from, at), first = length;
			if ((from.get(at) & 0xFFFF) == ENTRY) {
				// After its name, there are all variables that lead into it or out of it.
				first = 3 + text(from, at + 3).getBytes(StandardCharsets.UTF_8).length / Integer.BYTES + 1;
			}
			to.put(from.slice(at, first));
			for (int variable = first; variable < length; variable++) {
				if (!unused.contains(from.get(at + variable))) {
					to.put(from.get(at + variable));
				}
			}
			to.put(start, to.position() - start << 16 | from.get(at) & 0xFFFF);
		}
	}

	private static int length(IntBuffer words, int at) {
		int length = words.get(at) >>> 16;
		if (length == 0) {
			throw new IllegalArgumentException("This is not a shader");
		}
		return length;
	}

	private void read(IntBuffer words, Set<Integer> used) {
		Map<Integer, String> names = new HashMap<>();
		Map<Integer, Integer> places = new HashMap<>(), pointers = new HashMap<>(), sampled = new HashMap<>(), dimensions = new HashMap<>();
		int length;
		for (int at = HEADER; at < words.limit(); at += length) {
			length = length(words, at);
			switch (words.get(at) & 0xFFFF) {
				case NAME -> names.put(words.get(at + 1), text(words, at + 2));
				case DECORATE -> {
					if (words.get(at + 2) == LOCATION || words.get(at + 2) == BINDING) {
						places.put(words.get(at + 1), at + 3);
					}
				}
				case TYPE_IMAGE -> dimensions.put(words.get(at + 1), words.get(at + 3));
				case TYPE_SAMPLED_IMAGE -> sampled.put(words.get(at + 1), words.get(at + 2));
				case TYPE_POINTER -> pointers.put(words.get(at + 1), words.get(at + 3));
				case VARIABLE -> {
					int type = pointers.get(words.get(at + 1)), variable = words.get(at + 2);
					Map<String, Named> group = switch (words.get(at + 3)) {
						case INPUT -> used.contains(variable) ? this.inputs : null;
						case OUTPUT -> this.outputs;
						case BLOCK -> this.blocks;
						case FROM_OUTSIDE -> dimensions.getOrDefault(sampled.getOrDefault(type, type), -1) == DIMENSION_BUFFER ? this.texels : this.textures;
						default -> null;
					};
					// What has no number is a part of the language, like gl_Position.
					Integer place = places.get(variable);
					if (group != null && place != null) {
						// Blocks have the name in their type.
						group.put(names.getOrDefault(group == this.blocks ? type : variable, ""), new Named(words, place, used.contains(variable)));
					}
				}
				default -> { }
			}
		}
	}

	private static String text(IntBuffer words, int at) {
		StringBuilder text = new StringBuilder();
		for (int i = 0; ; i++) {
			int letter = words.get(at + i / 4) >>> 8 * (i % 4) & 0xFF;
			if (letter == 0) {
				return text.toString();
			}
			text.append((char) letter);
		}
	}

	ByteBuffer code() {
		return this.code;
	}

	@Override
	public void close() {
		MemoryUtil.memFree(this.code);
	}
}
