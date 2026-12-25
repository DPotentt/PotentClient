package io.github.dpotentt.potentclient.renderer;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

import org.lwjgl.system.MemoryUtil;

/**
 * Writes numbers, texts and blocks of data one after the other into memory that Rust can read.
 * Everything starts at a multiple of four bytes. The reading side is {@code renderer/core/src/packet.rs}.
 */
final class PacketWriter implements AutoCloseable {
	private ByteBuffer memory;

	PacketWriter(int size) {
		this.memory = MemoryUtil.memAlloc(size);
	}

	private void makeRoom(int bytes) {
		if (this.memory.remaining() < bytes) {
			this.memory = MemoryUtil.memRealloc(this.memory, Math.max(this.memory.capacity() * 2, this.memory.position() + bytes));
		}
	}

	PacketWriter number(int value) {
		this.makeRoom(Integer.BYTES);
		this.memory.putInt(value);
		return this;
	}

	PacketWriter decimal(float value) {
		return this.number(Float.floatToRawIntBits(value));
	}

	PacketWriter flag(boolean value) {
		return this.number(value ? 1 : 0);
	}

	/** The length in bytes, the bytes, and zeros up to the next multiple of four. */
	PacketWriter data(ByteBuffer data) {
		int length = data.remaining();
		int padding = -length & 3;
		this.number(length);
		this.makeRoom(length + padding);
		this.memory.put(data.duplicate());
		for (int i = 0; i < padding; i++) {
			this.memory.put((byte) 0);
		}
		return this;
	}

	PacketWriter text(String text) {
		return this.data(ByteBuffer.wrap(text.getBytes(StandardCharsets.UTF_8)));
	}

	long address() {
		return MemoryUtil.memAddress0(this.memory);
	}

	int length() {
		return this.memory.position();
	}

	/** What has been written so far. Only valid until more is written or this writer is closed. */
	ByteBuffer written() {
		return this.memory.duplicate().flip();
	}

	@Override
	public void close() {
		MemoryUtil.memFree(this.memory);
	}
}
