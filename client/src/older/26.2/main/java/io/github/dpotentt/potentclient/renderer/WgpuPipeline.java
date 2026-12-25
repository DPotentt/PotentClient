package io.github.dpotentt.potentclient.renderer;

import com.mojang.blaze3d.pipeline.CompiledRenderPipeline;
import java.util.Map;
import org.jspecify.annotations.Nullable;

final class WgpuPipeline implements CompiledRenderPipeline {
	private final WgpuDevice device;
	private final long handle;
	private final boolean fan;
	/** The numbers of what its shaders use. Something can have several of them. */
	private final Map<String, int[]> bindings;

	/** @param handle 0 if there is something wrong with it */
	WgpuPipeline(WgpuDevice device, long handle, boolean fan, Map<String, int[]> bindings) {
		this.device = device;
		this.handle = handle;
		this.fan = fan;
		this.bindings = bindings;
	}

	long handle() {
		return this.handle;
	}

	/** Whether it draws triangles that all have their first corner in common. */
	boolean isFan() {
		return this.fan;
	}

	/** Returns null if the shaders don't use this. */
	int @Nullable [] bindings(String name) {
		return this.bindings.get(name);
	}

	Map<String, int[]> bindings() {
		return this.bindings;
	}

	@Override
	public boolean isValid() {
		return this.handle != 0;
	}

	void close() {
		if (this.isValid()) {
			this.device.destroyLater(Command.DESTROY_PIPELINE, this.handle);
		}
	}
}
