package io.github.dpotentt.potentclient.renderer;

import org.jspecify.annotations.Nullable;
import org.lwjgl.sdl.SDLProperties;
import org.lwjgl.sdl.SDLVideo;

/** The window systems that the renderer knows, with SDL's names for what it needs to find a window there. */
enum WindowSystem {
	/** Without a window, as in tests. In the order of the numbers in {@code renderer/ffi/src/lib.rs}. */
	OFFSCREEN,
	X11,
	WAYLAND,
	WINDOWS;

	static @Nullable WindowSystem current() {
		String driver = SDLVideo.SDL_GetCurrentVideoDriver();
		return switch (driver) {
			case "offscreen", "dummy" -> OFFSCREEN;
			case "x11" -> X11;
			case "wayland" -> WAYLAND;
			case "windows" -> WINDOWS;
			case null, default -> null;
		};
	}

	long createSurface(RendererLibrary library, long window) {
		int properties = SDLVideo.SDL_GetWindowProperties(window);
		return switch (this) {
			case OFFSCREEN -> library.createSurface(this.ordinal(), 0, 0);
			case X11 -> library.createSurface(this.ordinal(),
					address(properties, SDLVideo.SDL_PROP_WINDOW_X11_DISPLAY_POINTER),
					SDLProperties.SDL_GetNumberProperty(properties, SDLVideo.SDL_PROP_WINDOW_X11_WINDOW_NUMBER, 0));
			case WAYLAND -> library.createSurface(this.ordinal(),
					address(properties, SDLVideo.SDL_PROP_WINDOW_WAYLAND_DISPLAY_POINTER),
					address(properties, SDLVideo.SDL_PROP_WINDOW_WAYLAND_SURFACE_POINTER));
			case WINDOWS -> library.createSurface(this.ordinal(),
					address(properties, SDLVideo.SDL_PROP_WINDOW_WIN32_HWND_POINTER),
					address(properties, SDLVideo.SDL_PROP_WINDOW_WIN32_INSTANCE_POINTER));
		};
	}

	private static long address(int properties, String name) {
		return SDLProperties.SDL_GetPointerProperty(properties, name, 0);
	}
}
