package io.github.dpotentt.potentclient.renderer;

import com.mojang.blaze3d.systems.GpuQuery;
import java.nio.LongBuffer;
import java.util.OptionalLong;
import org.lwjgl.system.MemoryStack;

/** Measures how long the graphics card works. It notes down when it begins, and when it's done. */
final class WgpuTimer implements GpuQuery {
	private final WgpuDevice device;
	private final long handle;
	private boolean closed;

	WgpuTimer(WgpuDevice device) {
		this.device = device;
		this.handle = device.library().createQueries(2);
		device.commands().writeTimestamp(this.handle, 0);
	}

	void stop() {
		this.device.commands().writeTimestamp(this.handle, 1);
	}

	@Override
	public OptionalLong getValue() {
		if (this.closed) {
			throw new IllegalStateException("The timer is closed");
		}
		try (MemoryStack stack = MemoryStack.stackPush()) {
			LongBuffer times = stack.mallocLong(2);
			this.device.library().times(this.handle, 0, times);
			if (times.get(0) == RendererLibrary.NO_TIME || times.get(1) == RendererLibrary.NO_TIME) {
				return OptionalLong.empty();
			}
			return OptionalLong.of(Math.round((times.get(1) - times.get(0)) * this.device.timestampPeriod()));
		}
	}

	@Override
	public void close() {
		if (!this.closed) {
			this.closed = true;
			this.device.destroyLater(Command.DESTROY_QUERIES, this.handle);
		}
	}
}
