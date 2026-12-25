package io.github.dpotentt.potentclient.renderer;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.renderpearl.backend.common.BaseGpuBuffer;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;

/** A piece of the graphics card's memory. */
class WgpuBuffer extends BaseGpuBuffer {
	private final WgpuDevice device;
	private final long handle;
	/** Where the processor sees the contents, or 0. */
	private final long memory;
	private @Nullable IndexType countsIn;
	private boolean closed;
	private int mappings;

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
		for (IndexType type : IndexType.values()) {
			if (countsUp(data.duplicate().order(ByteOrder.nativeOrder()), type)) {
				this.countsIn = type;
			}
		}
	}

	private static boolean countsUp(ByteBuffer data, IndexType type) {
		for (int number = 0; data.remaining() >= type.bytes; number++) {
			if (number != (type == IndexType.SHORT ? Short.toUnsignedInt(data.getShort()) : data.getInt())) {
				return false;
			}
		}
		return true;
	}

	/** Whether index number n is n itself, so that it makes no difference to draw without this buffer. */
	boolean countsUp(IndexType type) {
		return this.countsIn == type;
	}

	@Override
	public boolean isClosed() {
		return this.closed;
	}

	@Override
	public void close() {
		if (this.closed) {
			return;
		}
		this.closed = true;
		if (this.mappings != 0) {
			throw new IllegalStateException("Attempt to close a mapped buffer");
		}
		this.device.destroyLater(Command.DESTROY_BUFFER, this.handle);
	}

	@Override
	public GpuBufferSlice.MappedView map(long offset, long length, boolean read, boolean write) {
		if (this.isClosed()) {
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
		if (length > Integer.MAX_VALUE) {
			throw new IllegalArgumentException("Mapping buffer slice larger than 2GB is not supported");
		}
		// The buffer is always mapped, so there is nothing more to do than to count.
		GpuBufferSlice slice = this.slice(offset, length);
		this.mappings++;
		return new GpuBufferSlice.MappedView(slice, MemoryUtil.memByteBuffer(this.memory + offset, (int) length),
				new Runnable() {
					private boolean done;

					@Override
					public void run() {
						if (!this.done) {
							this.done = true;
							WgpuBuffer.this.mappings--;
						}
					}
				});
	}
}
