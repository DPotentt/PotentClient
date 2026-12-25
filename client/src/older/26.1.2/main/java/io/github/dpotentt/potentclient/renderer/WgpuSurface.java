package io.github.dpotentt.potentclient.renderer;

import com.mojang.blaze3d.textures.GpuTextureView;
import io.github.dpotentt.potentclient.PotentClient;
import io.github.dpotentt.potentclient.natives.NativeException;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.system.MemoryStack;

/** The part of the window that the game is drawn into. With OpenGL, the driver takes care of it, so the game doesn't know about it here. */
final class WgpuSurface {
	/** The ways to show pictures, as in {@code renderer/constants.json}, with the best one first. */
	private static final int IMMEDIATE = 0, MAILBOX = 1, FIFO = 2, FIFO_RELAXED = 3;
	private static final int[] WITH_VSYNC = {FIFO_RELAXED, FIFO}, WITHOUT = {IMMEDIATE, MAILBOX, FIFO};

	private final WgpuDevice device;
	private final long window, handle;
	private final int supported;
	private int width, height;
	private boolean vsync = true;
	private boolean fits;
	/** Whether there is a picture that nobody has seen yet. */
	private boolean drawn;
	private boolean closed;

	WgpuSurface(WgpuDevice device, long window) {
		WindowSystem system = WindowSystem.current();
		if (system == null) {
			throw new IllegalStateException("The renderer doesn't know this kind of window");
		}
		this.device = device;
		this.window = window;
		this.handle = system.createSurface(device.library(), window);
		this.supported = device.library().surfaceModes(this.handle);
	}

	/** Whether the renderer can draw into the windows of this system at all. */
	static boolean isPossible() {
		return WindowSystem.current() != null;
	}

	void setVsync(boolean isWanted) {
		this.fits &= isWanted == this.vsync;
		this.vsync = isWanted;
	}

	private int mode() {
		for (int mode : this.vsync ? WITH_VSYNC : WITHOUT) {
			if ((this.supported & 1 << mode) != 0) {
				return mode;
			}
		}
		throw new IllegalStateException("The window can't show anything");
	}

	/** Draws the finished picture into the window, if it has room for one. */
	void show(GpuTextureView view) {
		int nextWidth, nextHeight;
		try (MemoryStack stack = MemoryStack.stackPush()) {
			var x = stack.mallocInt(1);
			var y = stack.mallocInt(1);
			GLFW.glfwGetFramebufferSize(this.window, x, y);
			nextWidth = x.get(0);
			nextHeight = y.get(0);
		}
		if (nextWidth <= 0 || nextHeight <= 0 || this.drawn) {
			return;
		}
		RendererLibrary library = this.device.library();
		try {
			if (!this.fits || nextWidth != this.width || nextHeight != this.height) {
				library.configureSurface(this.handle, nextWidth, nextHeight, this.mode());
				this.width = nextWidth;
				this.height = nextHeight;
			}
			this.fits = library.acquire(this.handle);
		} catch (NativeException e) {
			// The window is changing right now. The next frame tries it again.
			this.fits = false;
			PotentClient.LOG.debug("This frame isn't shown", e);
			return;
		}
		this.device.commands().drawToSurface(this.handle, WgpuTextureView.handleOf(view));
		this.drawn = true;
	}

	/** After everything was submitted. */
	void present() {
		if (this.drawn) {
			this.drawn = false;
			this.device.library().present(this.handle);
		}
	}

	void close() {
		if (!this.closed) {
			this.closed = true;
			this.device.library().destroySurface(this.handle);
		}
	}
}
