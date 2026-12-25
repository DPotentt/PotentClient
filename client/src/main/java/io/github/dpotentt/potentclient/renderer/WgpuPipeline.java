package io.github.dpotentt.potentclient.renderer;

import com.mojang.renderpearl.backend.api.BackendRenderPipeline;
import java.util.concurrent.atomic.AtomicBoolean;

final class WgpuPipeline implements BackendRenderPipeline {
	private final WgpuDevice device;
	private final long handle;
	private final boolean fan;
	private final AtomicBoolean closed = new AtomicBoolean();

	WgpuPipeline(WgpuDevice device, long handle, boolean fan) {
		this.device = device;
		this.handle = handle;
		this.fan = fan;
	}

	long handle() {
		return this.handle;
	}

	/** Whether it draws triangles that all have their first corner in common. */
	boolean isFan() {
		return this.fan;
	}

	@Override
	public boolean isClosed() {
		return this.closed.get();
	}

	/** Pipelines are made on several threads, so they may also be closed on any. */
	@Override
	public void close() {
		if (this.closed.compareAndSet(false, true)) {
			this.device.destroyLater(Command.DESTROY_PIPELINE, this.handle);
		}
	}
}
