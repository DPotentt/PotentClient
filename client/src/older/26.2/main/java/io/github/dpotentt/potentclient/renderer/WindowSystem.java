package io.github.dpotentt.potentclient.renderer;

import org.jspecify.annotations.Nullable;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWNativeWayland;
import org.lwjgl.glfw.GLFWNativeWin32;
import org.lwjgl.glfw.GLFWNativeX11;
import org.lwjgl.system.windows.WindowsLibrary;

/** The window systems that the renderer knows, with GLFW's ways to find a window there. In the order of the numbers in {@code renderer/ffi/src/lib.rs}. */
enum WindowSystem {
	/** Without a window, as in tests. */
	OFFSCREEN,
	X11,
	WAYLAND,
	WINDOWS;

	static @Nullable WindowSystem current() {
		return switch (GLFW.glfwGetPlatform()) {
			case GLFW.GLFW_PLATFORM_NULL -> OFFSCREEN;
			case GLFW.GLFW_PLATFORM_X11 -> X11;
			case GLFW.GLFW_PLATFORM_WAYLAND -> WAYLAND;
			case GLFW.GLFW_PLATFORM_WIN32 -> WINDOWS;
			default -> null;
		};
	}

	static String name(int platform) {
		return platform == GLFW.GLFW_PLATFORM_COCOA ? "macOS" : "system number " + platform;
	}

	long createSurface(RendererLibrary library, long window) {
		return switch (this) {
			case OFFSCREEN -> library.createSurface(this.ordinal(), 0, 0);
			case X11 -> library.createSurface(this.ordinal(), GLFWNativeX11.glfwGetX11Display(), GLFWNativeX11.glfwGetX11Window(window));
			case WAYLAND -> library.createSurface(this.ordinal(), GLFWNativeWayland.glfwGetWaylandDisplay(), GLFWNativeWayland.glfwGetWaylandWindow(window));
			// Any library of the program will do.
			case WINDOWS -> library.createSurface(this.ordinal(), GLFWNativeWin32.glfwGetWin32Window(window), WindowsLibrary.HINSTANCE);
		};
	}
}
