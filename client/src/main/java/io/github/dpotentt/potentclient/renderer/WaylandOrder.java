//? file >=26.3
package io.github.dpotentt.potentclient.renderer;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import io.github.dpotentt.potentclient.PotentClient;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import org.lwjgl.sdl.SDLProperties;
import org.lwjgl.sdl.SDLVideo;

/**
 * Protects GNOME's desktop from a game that ends without warning.
 *
 * <p>If a program disappears, a Wayland desktop removes what is left of it in the order of its numbers. GNOME 46, which
 * Ubuntu 24.04 has, crashes with everything that is open if a window's surface goes before the "exported handle" that
 * SDL makes for every window. A new thing gets a number that has become free, or else the next higher one, so
 * it's a matter of luck: Mojang's Vulkan renderer happens to leave free numbers behind before the window is made, and
 * ours doesn't. This makes sure of it. The window's surface gets a higher number than everything that belongs to it.
 */
@SuppressWarnings("restricted")
final class WaylandOrder {
	/** More than SDL and the graphics driver need until the handle is there, which is about 20. */
	private static final int NUMBERS = 64;
	/** The request {@code wl_display.sync}. The desktop answers it and frees its number at once. */
	private static final int SYNC = 0;

	private WaylandOrder() {
	}

	/** Uses up some numbers. They are free again as soon as the game listens to the desktop, after the window was made. */
	static void beforeWindow() {
		if (!"wayland".equals(SDLVideo.SDL_GetCurrentVideoDriver())) {
			return;
		}
		long display = SDLProperties.SDL_GetPointerProperty(SDLProperties.SDL_GetGlobalProperties(),
				SDLVideo.SDL_PROP_GLOBAL_VIDEO_WAYLAND_WL_DISPLAY_POINTER, 0);
		if (display == 0) {
			return;
		}
		try (Arena arena = Arena.ofConfined()) {
			SymbolLookup wayland = SymbolLookup.libraryLookup("libwayland-client.so.0", Arena.global());
			Linker linker = Linker.nativeLinker();
			var request = linker.downcallHandle(wayland.findOrThrow("wl_proxy_marshal_array_constructor"),
					FunctionDescriptor.of(ADDRESS, ADDRESS, JAVA_INT, ADDRESS, ADDRESS));
			var forget = linker.downcallHandle(wayland.findOrThrow("wl_proxy_destroy"), FunctionDescriptor.ofVoid(ADDRESS));
			MemorySegment answer = wayland.findOrThrow("wl_callback_interface");
			// The only argument is the number of the answer. The library fills it in.
			MemorySegment arguments = arena.allocate(JAVA_LONG);
			for (int i = 0; i < NUMBERS; i++) {
				MemorySegment callback = (MemorySegment) request.invokeExact(MemorySegment.ofAddress(display), SYNC, arguments, answer);
				if (callback.address() == 0) {
					return;
				}
				forget.invokeExact(callback);
			}
		} catch (Throwable e) {
			// The game works without this.
			PotentClient.LOG.warn("The order of the window's parts couldn't be prepared", e);
		}
	}
}
