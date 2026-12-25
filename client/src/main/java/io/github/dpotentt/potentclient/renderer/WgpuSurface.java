package io.github.dpotentt.potentclient.renderer;

import com.mojang.renderpearl.api.device.GpuSurface;
import com.mojang.renderpearl.api.device.SurfaceException;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.backend.api.CommandEncoderBackend;
import com.mojang.renderpearl.backend.api.GpuSurfaceBackend;
import io.github.dpotentt.potentclient.natives.NativeException;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/** The part of the window that the game is drawn into. */
final class WgpuSurface implements GpuSurfaceBackend {
	private final WgpuDevice device;
	private final long handle;
	private final Set<GpuSurface.PresentMode> modes = EnumSet.noneOf(GpuSurface.PresentMode.class);
	private boolean fits = true;
	private boolean closed;

	WgpuSurface(WgpuDevice device, long window) {
		WindowSystem system = WindowSystem.current();
		if (system == null) {
			throw new IllegalStateException("The renderer doesn't know this kind of window");
		}
		this.device = device;
		this.handle = system.createSurface(device.library(), window);
		int supported = device.library().surfaceModes(this.handle);
		for (GpuSurface.PresentMode mode : GpuSurface.PresentMode.values()) {
			if ((supported & 1 << mode.ordinal()) != 0) {
				this.modes.add(mode);
			}
		}
	}

	/** Whether the renderer can draw into the windows of this system at all. */
	static boolean isPossible() {
		return WindowSystem.current() != null;
	}

	//? if >=26.4
	@Override
	public boolean isDXGI() {
		return false;
	}
	//? end

	@Override
	public void configure(GpuSurface.Configuration config) throws SurfaceException {
		try {
			this.device.library().configureSurface(this.handle, config.width(), config.height(),
					config.presentMode().ordinal());
			this.fits = true;
		} catch (NativeException e) {
			throw new SurfaceException(e);
		}
	}

	@Override
	public boolean isSuboptimal() {
		return !this.fits;
	}

	@Override
	public void acquireNextTexture() throws SurfaceException {
		try {
			this.fits = this.device.library().acquire(this.handle);
		} catch (NativeException e) {
			this.fits = false;
			throw new SurfaceException(e);
		}
	}

	@Override
	public void blitFromTexture(CommandEncoderBackend encoder, GpuTextureView view) {
		this.device.commands().drawToSurface(this.handle, WgpuTextureView.handleOf(view));
	}

	@Override
	public void present() {
		this.device.library().present(this.handle);
	}

	@Override
	public Collection<GpuSurface.PresentMode> supportedPresentModes() {
		return Collections.unmodifiableSet(this.modes);
	}

	@Override
	public void close() {
		if (!this.closed) {
			this.closed = true;
			this.device.library().destroySurface(this.handle);
		}
	}
}
