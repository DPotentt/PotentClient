package io.github.dpotentt.potentclient.renderer;

import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import it.unimi.dsi.fastutil.ints.IntList;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import org.joml.Vector4fc;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;

/**
 * Everything that the game wants to have drawn, until it submits its work. It is written into memory that Rust can
 * read, so that thousands of commands need only one call. {@code renderer/core/src/commands/mod.rs} reads it.
 */
final class Commands {
	private static final int CONTENTS_LOAD = 1;
	private static final int CONTENTS_STORE = 2;
	private static final int CONTENTS_CLEAR = 4;
	/** The length of a command has to fit into three bytes. */
	private static final int LONGEST = 1 << 24;

	private long memory;
	/** Counted in words of four bytes, like {@link #length}. */
	private int capacity = 1 << 16;
	private int length;

	Commands() {
		this.memory = MemoryUtil.nmemAllocChecked((long) this.capacity * Integer.BYTES);
	}

	long address() {
		return this.memory;
	}

	int length() {
		return this.length;
	}

	void clear() {
		this.length = 0;
	}

	/** Begins a command. Exactly the announced number of words has to follow. */
	private void start(Command command, int words) {
		if (words >= LONGEST) {
			throw new IllegalArgumentException(command + " is too long: " + words);
		}
		int needed = this.length + 1 + words;
		if (needed > this.capacity) {
			this.capacity = Math.max(needed, this.capacity * 2);
			this.memory = MemoryUtil.nmemReallocChecked(this.memory, (long) this.capacity * Integer.BYTES);
		}
		this.word(command.ordinal() | words << 8);
	}

	private long end() {
		return this.memory + (long) this.length * Integer.BYTES;
	}

	void word(int value) {
		MemoryUtil.memPutInt(this.end(), value);
		this.length++;
	}

	private void decimal(float value) {
		this.word(Float.floatToRawIntBits(value));
	}

	/** A handle or a size. Takes two words. */
	private void big(long value) {
		MemoryUtil.memPutLong(this.end(), value);
		this.length += 2;
	}

	private void bytes(long source, int count) {
		int words = wordsFor(count);
		if (words > 0) {
			// Zeros behind the last byte.
			MemoryUtil.memPutInt(this.end() + (words - 1L) * Integer.BYTES, 0);
			MemoryUtil.memCopy(source, this.end(), count);
			this.length += words;
		}
	}

	private static int wordsFor(int bytes) {
		return bytes + 3 >> 2;
	}

	void copyBuffer(long source, long sourceOffset, long target, long targetOffset, long bytes) {
		this.start(Command.COPY_BUFFER, 10);
		this.copy(source, sourceOffset, target, targetOffset, bytes);
	}

	/** Like {@link #copyBuffer}, but it happens before everything else in this submission. */
	void fillBuffer(long source, long sourceOffset, long target, long targetOffset, long bytes) {
		this.start(Command.FILL_BUFFER, 10);
		this.copy(source, sourceOffset, target, targetOffset, bytes);
	}

	private void copy(long source, long sourceOffset, long target, long targetOffset, long bytes) {
		this.big(source);
		this.big(sourceOffset);
		this.big(target);
		this.big(targetOffset);
		this.big(bytes);
	}

	/** @param rowPixels how many pixels in the buffer are between two that lie on top of each other */
	void copyBufferToTexture(long buffer, long offset, int rowPixels, long texture, int mip, int layer, int x, int y,
			int width, int height) {
		this.start(Command.COPY_BUFFER_TO_TEXTURE, 13);
		this.big(buffer);
		this.big(offset);
		this.word(rowPixels);
		this.big(texture);
		this.word(mip);
		this.word(layer);
		this.area(x, y, width, height);
	}

	void copyTextureToBuffer(long texture, int mip, int x, int y, int width, int height, long buffer, long offset) {
		this.start(Command.COPY_TEXTURE_TO_BUFFER, 11);
		this.big(texture);
		this.word(mip);
		this.area(x, y, width, height);
		this.big(buffer);
		this.big(offset);
	}

	void copyTexture(long source, long target, int mip, int targetX, int targetY, int sourceX, int sourceY, int width,
			int height) {
		this.start(Command.COPY_TEXTURE, 11);
		this.big(source);
		this.big(target);
		this.word(mip);
		this.word(targetX);
		this.word(targetY);
		this.area(sourceX, sourceY, width, height);
	}

	private void area(int x, int y, int width, int height) {
		this.word(x);
		this.word(y);
		this.word(width);
		this.word(height);
	}

	void clearColor(long texture, Vector4fc color) {
		this.start(Command.CLEAR_COLOR, 6);
		this.big(texture);
		this.color(color);
	}

	private void color(Vector4fc color) {
		this.decimal(color.x());
		this.decimal(color.y());
		this.decimal(color.z());
		this.decimal(color.w());
	}

	void clearDepth(long texture, float depth) {
		this.start(Command.CLEAR_DEPTH, 3);
		this.big(texture);
		this.decimal(depth);
	}

	void clearStencil(long texture, int value) {
		this.start(Command.CLEAR_STENCIL, 3);
		this.big(texture);
		this.word(value);
	}

	/**
	 * What comes next until the end of the command are its parts. {@link PassWriter} knows them.
	 *
	 * @param words how many parts there are, without the area and the name
	 * @param name for tools that show what a program draws; empty if nobody is looking
	 */
	void beginPass(int words, int x, int y, int width, int height, ByteBuffer name) {
		this.start(Command.BEGIN_PASS, 4 + words + wordsFor(name.remaining()));
		this.area(x, y, width, height);
	}

	/** A picture that is drawn into. Without {@code clear}, colour and depth have no meaning. */
	void attachment(long view, boolean load, boolean store, boolean clear, @Nullable Vector4fc color, float depth, int stencil) {
		this.big(view);
		this.word((load ? CONTENTS_LOAD : 0) | (store ? CONTENTS_STORE : 0) | (clear ? CONTENTS_CLEAR : 0));
		if (color == null) {
			for (int i = 0; i < 4; i++) {
				this.decimal(0);
			}
		} else {
			this.color(color);
		}
		this.decimal(depth);
		this.word(stencil);
	}

	/** The last part of a pass. */
	void passName(ByteBuffer name) {
		this.word(name.remaining());
		this.bytes(MemoryUtil.memAddress(name), name.remaining());
	}

	void nextSubpass() {
		this.start(Command.NEXT_SUBPASS, 0);
	}

	void endPass() {
		this.start(Command.END_PASS, 0);
	}

	void setPipeline(long pipeline) {
		this.start(Command.SET_PIPELINE, 2);
		this.big(pipeline);
	}

	void setBuffer(int binding, long buffer, long offset, long bytes) {
		this.start(Command.SET_BUFFER, 7);
		this.word(binding);
		this.big(buffer);
		this.big(offset);
		this.big(bytes);
	}

	/** @param sampler 0 if the texture is one that the same pass draws into */
	void setTexture(int binding, long view, long sampler) {
		this.start(Command.SET_TEXTURE, 5);
		this.word(binding);
		this.big(view);
		this.big(sampler);
	}

	void setImmediates(ByteBuffer data) {
		this.start(Command.SET_IMMEDIATES, wordsFor(data.remaining()));
		this.bytes(MemoryUtil.memAddress(data), data.remaining());
	}

	void setViewport(int x, int y, int width, int height) {
		this.start(Command.SET_VIEWPORT, 4);
		this.area(x, y, width, height);
	}

	void setScissor(int x, int y, int width, int height) {
		this.start(Command.SET_SCISSOR, 4);
		this.area(x, y, width, height);
	}

	void resetScissor() {
		this.start(Command.RESET_SCISSOR, 0);
	}

	void setVertexBuffer(int slot, long buffer, long offset, long bytes) {
		this.start(Command.SET_VERTEX_BUFFER, 7);
		this.word(slot);
		this.big(buffer);
		this.big(offset);
		this.big(bytes);
	}

	void setIndexBuffer(long buffer, int type) {
		this.start(Command.SET_INDEX_BUFFER, 3);
		this.big(buffer);
		this.word(type);
	}

	void draw(int vertices, int instances, int firstVertex, int firstInstance) {
		this.start(Command.DRAW, 4);
		this.word(vertices);
		this.word(instances);
		this.word(firstVertex);
		this.word(firstInstance);
	}

	void drawIndexed(int indices, int instances, int firstIndex, int vertexOffset, int firstInstance) {
		this.start(Command.DRAW_INDEXED, 5);
		this.word(indices);
		this.word(instances);
		this.word(firstIndex);
		this.word(vertexOffset);
		this.word(firstInstance);
	}

	/** @param draws first vertex and number of vertices, for each draw */
	void multiDraw(IntBuffer draws, int instances, int firstInstance, int count) {
		this.multiDraw(Command.MULTI_DRAW, draws, instances, firstInstance, count * 2);
	}

	/** @param draws first index, number of indices and what to add to each index, for each draw */
	void multiDrawIndexed(IntBuffer draws, int instances, int firstInstance, int count) {
		this.multiDraw(Command.MULTI_DRAW_INDEXED, draws, instances, firstInstance, count * 3);
	}

	private void multiDraw(Command command, IntBuffer draws, int instances, int firstInstance, int numbers) {
		this.start(command, 2 + numbers);
		this.word(instances);
		this.word(firstInstance);
		this.bytes(MemoryUtil.memAddress(draws), numbers * Integer.BYTES);
	}

	void drawIndirect(boolean indexed, long buffer, long offset, int count) {
		this.start(indexed ? Command.DRAW_INDEXED_INDIRECT : Command.DRAW_INDIRECT, 5);
		this.big(buffer);
		this.big(offset);
		this.word(count);
	}

	/**
	 * Tells what will be drawn of the world, before the pass.
	 *
	 * @param solid how many of the draws, at the beginning, can't be looked through
	 * @param boxes for each section that the draws belong to
	 */
	void prepareTerrain(long draws, long drawsOffset, int count, int solid, long sections, long sectionsOffset, int numbers, IntList boxes) {
		this.start(Command.PREPARE_TERRAIN, 11 + boxes.size());
		this.big(draws);
		this.big(drawsOffset);
		this.word(count);
		this.word(solid);
		this.big(sections);
		this.big(sectionsOffset);
		this.word(numbers);
		for (int i = 0; i < boxes.size(); i++) {
			this.word(boxes.getInt(i));
		}
	}

	/** Draws of the world come next. The buffers are the ones that the game's shader reads about the camera. */
	void beginTerrain(boolean solid, GpuBufferSlice... camera) {
		this.start(Command.BEGIN_TERRAIN, 1 + camera.length * 4);
		this.word(solid ? 1 : 0);
		for (GpuBufferSlice slice : camera) {
			this.big(WgpuBuffer.handleOf(slice.buffer()));
			this.big(slice.offset());
		}
	}

	void endTerrain() {
		this.start(Command.END_TERRAIN, 0);
	}

	void writeTimestamp(long queries, int index) {
		this.start(Command.WRITE_TIMESTAMP, 3);
		this.big(queries);
		this.word(index);
	}

	void pushGroup(ByteBuffer name) {
		this.start(Command.PUSH_GROUP, 1 + wordsFor(name.remaining()));
		this.word(name.remaining());
		this.bytes(MemoryUtil.memAddress(name), name.remaining());
	}

	void popGroup() {
		this.start(Command.POP_GROUP, 0);
	}

	void drawToSurface(long surface, long view) {
		this.start(Command.DRAW_TO_SURFACE, 4);
		this.big(surface);
		this.big(view);
	}

	/** @param command one of those that begin with DESTROY */
	void destroy(Command command, long handle) {
		this.start(command, 2);
		this.big(handle);
	}
}
