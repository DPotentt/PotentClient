//? file >=26.2
package io.github.dpotentt.potentclient.renderer;

import com.mojang.renderpearl.api.commands.GpuQueryPool;
import java.nio.LongBuffer;
import java.util.OptionalLong;
import org.lwjgl.system.MemoryStack;

/** A list of times that the graphics card notes down while it works. */
final class WgpuQueryPool implements GpuQueryPool {
	private final WgpuDevice device;
	private final long handle;
	private final int size;
	private boolean closed;

	WgpuQueryPool(WgpuDevice device, long handle, int size) {
		this.device = device;
		this.handle = handle;
		this.size = size;
	}

	static long handleOf(GpuQueryPool pool) {
		return ((WgpuQueryPool) pool).handle;
	}

	@Override
	public int size() {
		return this.size;
	}

	@Override
	public OptionalLong getValue(int index) {
		return this.getValues(index, 1)[0];
	}

	@Override
	public OptionalLong[] getValues(int index, int count) {
		if (index + count > this.size) {
			throw new IndexOutOfBoundsException("The times " + index + " to " + (index + count) + " of " + this.size);
		}
		OptionalLong[] values = new OptionalLong[count];
		try (MemoryStack stack = MemoryStack.stackPush()) {
			LongBuffer times = stack.mallocLong(count);
			this.device.library().times(this.handle, index, times);
			for (int i = 0; i < count; i++) {
				long time = times.get(i);
				values[i] = time == RendererLibrary.NO_TIME ? OptionalLong.empty() : OptionalLong.of(time);
			}
		}
		return values;
	}

	@Override
	public void close() {
		if (!this.closed) {
			this.closed = true;
			this.device.destroyLater(Command.DESTROY_QUERIES, this.handle);
		}
	}
}
