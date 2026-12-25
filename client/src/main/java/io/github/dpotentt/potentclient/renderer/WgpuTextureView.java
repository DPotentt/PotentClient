package io.github.dpotentt.potentclient.renderer;

import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.backend.common.BaseGpuTextureView;

final class WgpuTextureView extends BaseGpuTextureView {
	private final WgpuDevice device;
	private final WgpuTexture texture;
	private final long handle;
	private boolean closed;

	WgpuTextureView(WgpuDevice device, long handle, WgpuTexture texture, int firstMip, int mips) {
		super(texture, firstMip, mips);
		this.device = device;
		this.texture = texture;
		this.handle = handle;
		texture.addView();
	}

	static long handleOf(GpuTextureView view) {
		return ((WgpuTextureView) view).handle;
	}

	@Override
	public boolean isClosed() {
		return this.closed;
	}

	@Override
	public void close() {
		if (!this.closed) {
			this.closed = true;
			this.device.destroyLater(Command.DESTROY_VIEW, this.handle);
			this.texture.removeView();
		}
	}
}
