package io.github.dpotentt.potentclient.renderer;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.backend.common.BaseGpuTexture;

final class WgpuTexture extends BaseGpuTexture {
	private final WgpuDevice device;
	private final long handle;
	private boolean closed;
	/** A closed texture stays until nobody looks at it any more. */
	private int views;

	WgpuTexture(WgpuDevice device, long handle, @GpuTexture.Usage int usage, String label, GpuFormat format, int width,
			int height, int layers, int mips) {
		super(usage, label, format, width, height, layers, mips);
		this.device = device;
		this.handle = handle;
	}

	static long handleOf(GpuTexture texture) {
		return ((WgpuTexture) texture).handle;
	}

	long handle() {
		return this.handle;
	}

	@Override
	public boolean isClosed() {
		return this.closed;
	}

	@Override
	public void close() {
		if (!this.closed) {
			this.closed = true;
			this.destroyIfUnused();
		}
	}

	void addView() {
		this.views++;
	}

	void removeView() {
		this.views--;
		this.destroyIfUnused();
	}

	private void destroyIfUnused() {
		if (this.closed && this.views == 0) {
			this.device.destroyLater(Command.DESTROY_TEXTURE, this.handle);
		}
	}
}
