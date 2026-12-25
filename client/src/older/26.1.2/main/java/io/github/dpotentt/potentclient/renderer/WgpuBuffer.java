package io.github.dpotentt.potentclient.renderer;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;

/** A piece of the graphics card's memory. */
final class WgpuBuffer extends GpuBuffer {
	private final WgpuDevice device;
	private final long handle;
	/** Where the processor sees the contents, or 0. */
	private final long memory;
	private VertexFormat.@Nullable IndexType countsIn;
	private boolean closed;

	WgpuBuffer(WgpuDevice device, long handle, long memory, @GpuBuffer.Usage int usage, long size) {
		super(usage, size);
		this.device = device;
		this.handle = handle;
		this.memory = memory;
	}

	static long handleOf(GpuBuffer buffer) {
		return ((WgpuBuffer) buffer).handle;
	}

	long handle() {
		return this.handle;
	}

	/** Notices whether these indices, the contents of the buffer, are only 0, 1, 2 and so on. */
	void rememberIndices(ByteBuffer data) {
		for (VertexFormat.IndexType type : VertexFormat.IndexType.values()) {
			if (countsUp(data.duplicate().order(ByteOrder.nativeOrder()), type)) {
				this.countsIn = type;
			}
		}
	}

	private static boolean countsUp(ByteBuffer data, VertexFormat.IndexType type) {
		for (int number = 0; data.remaining() >= type.bytes; number++) {
			if (number != (type == VertexFormat.IndexType.SHORT ? Short.toUnsignedInt(data.getShort()) : data.getInt())) {
				return false;
			}
		}
		return true;
	}

	/** Whether index number n is n itself, so that it makes no difference to draw without this buffer. */
	boolean countsUp(VertexFormat.IndexType type) {
		return this.countsIn == type;
	}

	@Override
	public boolean isClosed() {
		return this.closed;
	}

	@Override
	public void close() {
		if (!this.closed) {
			this.closed = true;
			this.device.destroyLater(Command.DESTROY_BUFFER, this.handle);
		}
	}

	MappedView map(long offset, long length, boolean read, boolean write) {
		if (this.closed) {
			throw new IllegalStateException("Buffer already closed");
		}
		if (!read && !write) {
			throw new IllegalArgumentException("At least read or write must be true");
		}
		if (read && (this.usage() & USAGE_MAP_READ) == 0) {
			throw new IllegalStateException("Buffer is not readable");
		}
		if (write && (this.usage() & USAGE_MAP_WRITE) == 0) {
			throw new IllegalStateException("Buffer is not writable");
		}
		if (offset < 0 || length < 0 || offset + length > this.size() || length > Integer.MAX_VALUE) {
			throw new IllegalArgumentException("Can't show " + length + " bytes from " + offset + " of a buffer with " + this.size());
		}
		// The buffer is always mapped, so there is nothing more to do.
		ByteBuffer data = MemoryUtil.memByteBuffer(this.memory + offset, (int) length);
		return new MappedView() {
			@Override
			public ByteBuffer data() {
				return data;
			}

			@Override
			public void close() {
			}
		};
	}
}
