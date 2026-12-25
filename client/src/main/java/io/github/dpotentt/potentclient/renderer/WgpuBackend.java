package io.github.dpotentt.potentclient.renderer;

import com.mojang.renderpearl.api.device.BackendCreationException;
import com.mojang.renderpearl.api.device.GpuBackend;
import com.mojang.renderpearl.api.device.GpuDebugOptions;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.frontend.FrontendGpuDevice;
import io.github.dpotentt.potentclient.natives.NativeException;
import io.github.dpotentt.potentclient.natives.NativeLibrary;
import java.io.IOException;
import org.jspecify.annotations.Nullable;
import org.lwjgl.sdl.SDLError;
import org.lwjgl.sdl.SDLVideo;
import org.lwjgl.sdl.SDLVulkan;

/**
 * Offers Potent Client's renderer to the game, as one more way to draw next to Mojang's Vulkan and OpenGL renderers.
 * If it doesn't work on a computer, it says so with the exception that the game expects, and the game takes the next
 * one.
 */
public final class WgpuBackend implements GpuBackend {
	/** The launcher sets this Java property to {@code wgpu} if the player wants this renderer. */
	private static final String PROPERTY = "potent.renderer";

	private static @Nullable String problem;

	private boolean loaded;

	/** Why the renderer isn't used although the player wants it, or null. */
	public static @Nullable String problem() {
		return problem;
	}

	/** Puts this renderer in front of Mojang's if the player wants it. */
	public static GpuBackend[] inFrontOf(GpuBackend[] others) {
		if (!"wgpu".equals(System.getProperty(PROPERTY))) {
			return others;
		}
		GpuBackend[] all = new GpuBackend[others.length + 1];
		all[0] = new WgpuBackend();
		System.arraycopy(others, 0, all, 1, others.length);
		return all;
	}

	@Override
	public String getName() {
		return WgpuDevice.NAME;
	}

	@Override
	public void loadLibrary() throws BackendCreationException {
		if (!this.loaded && !SDLVulkan.SDL_Vulkan_LoadLibrary((CharSequence) null)) {
			throw failure("Vulkan is not supported: " + SDLError.SDL_GetError(),
					BackendCreationException.Reason.VULKAN_LOADER_MISSING, null);
		}
		this.loaded = true;
	}

	@Override
	public void unloadLibrary() {
		if (this.loaded) {
			this.loaded = false;
			SDLVulkan.SDL_Vulkan_UnloadLibrary();
		}
	}

	@Override
	public long createWindow(@Nullable String title, int width, int height, long flags) {
		WaylandOrder.beforeWindow();
		return SDLVideo.SDL_CreateWindow(title, width, height, SDLVideo.SDL_WINDOW_VULKAN | flags);
	}

	@Override
	//? if >=26.4
	public GpuDevice createDevice(String applicationName, int applicationVersion, GpuDebugOptions options)
			throws BackendCreationException {
	//? else
	//- public GpuDevice createDevice(GpuDebugOptions options) throws BackendCreationException {
	//? end
		if (!WgpuSurface.isPossible()) {
			throw failure("Can't draw into windows of " + SDLVideo.SDL_GetCurrentVideoDriver(),
					BackendCreationException.Reason.PLATFORM_ERROR, null);
		}
		try {
			//? if >=26.4
			boolean debug = options.useValidationLayers() || options.shaderDebug();
			//? else
			//- boolean debug = options.useValidationLayers();
			//? end
			// The same property that the game's own Vulkan renderer listens to.
			boolean allowSoftware = System.getProperty("renderpearl.vulkan.allowcpudevice") != null;
			WgpuDevice device = new WgpuDevice(new RendererLibrary(NativeLibrary.load(), debug, allowSoftware));
			//? if >=26.4
			return new FrontendGpuDevice(device, options);
			//? else
			//- return new FrontendGpuDevice(device);
			//? end
		} catch (NativeException e) {
			throw failure(e.getMessage(), switch (e.kind()) {
				case NO_GRAPHICS_CARD -> BackendCreationException.Reason.VULKAN_NO_DEVICE;
				case MISSING_FEATURES -> BackendCreationException.Reason.VULKAN_MISSING_FEATURE;
				default -> BackendCreationException.Reason.OTHER;
			}, e);
		} catch (IOException | IllegalArgumentException e) {
			// The library isn't there, or the operating system doesn't want to load it.
			throw failure(e.getMessage(), BackendCreationException.Reason.PLATFORM_ERROR, e);
		}
	}

	private static BackendCreationException failure(@Nullable String text, BackendCreationException.Reason reason,
			@Nullable Exception cause) {
		problem = text == null ? "unknown" : text;
		BackendCreationException failure = new BackendCreationException(problem, reason);
		if (cause != null) {
			failure.initCause(cause);
		}
		return failure;
	}
}
