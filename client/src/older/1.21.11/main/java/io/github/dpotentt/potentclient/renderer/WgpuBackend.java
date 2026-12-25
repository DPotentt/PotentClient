package io.github.dpotentt.potentclient.renderer;

import com.mojang.blaze3d.shaders.ShaderSource;
import com.mojang.blaze3d.systems.GpuDevice;
import io.github.dpotentt.potentclient.PotentClient;
import io.github.dpotentt.potentclient.natives.NativeException;
import io.github.dpotentt.potentclient.natives.NativeLibrary;
import java.io.IOException;
import org.jspecify.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * Puts Potent Client's renderer in the place of Mojang's. This version of the game knows only one, and it opens the window before it asks for
 * the graphics card. After that, the window can't change its mind, so everything that may not work is tried before.
 */
public final class WgpuBackend {
	/** The launcher sets this Java property to {@code wgpu} if the player wants this renderer. */
	private static final String PROPERTY = "potent.renderer";

	private static @Nullable String problem;
	private static @Nullable RendererLibrary library;
	private static @Nullable WgpuDevice device;

	private WgpuBackend() {
	}

	/** Why the renderer isn't used although the player wants it, or null. */
	public static @Nullable String problem() {
		return problem;
	}

	/** Whether the player wants this renderer. Nobody knows yet whether it works. */
	public static boolean isWanted() {
		return "wgpu".equals(System.getProperty(PROPERTY));
	}

	/** Before the window opens: if the player wants this renderer and it works here, the window will not belong to OpenGL. */
	public static void prepareWindow() {
		if (!isWanted()) {
			return;
		}
		String mod = OpenGlMods.find();
		if (mod != null) {
			fail("the mod " + mod + " needs OpenGL");
			return;
		}
		if (!WgpuSurface.isPossible()) {
			fail("Can't draw into windows of " + WindowSystem.name(GLFW.glfwGetPlatform()));
			return;
		}
		try {
			boolean allowSoftware = System.getProperty("renderpearl.vulkan.allowcpudevice") != null;
			// Nobody knows yet whether the game wants names for everything, so only the tests get them.
			library = new RendererLibrary(NativeLibrary.load(), WgpuDevice.STRICT, allowSoftware);
			GLFW.glfwWindowHint(GLFW.GLFW_CLIENT_API, GLFW.GLFW_NO_API);
		} catch (NativeException | IOException | IllegalArgumentException e) {
			// There is no graphics card for it, or the library isn't there, or the operating system doesn't want to load it.
			fail(e.getMessage());
		}
	}

	private static void fail(@Nullable String text) {
		problem = text == null ? "unknown" : text;
		PotentClient.LOG.error("{} can't be used, so the game draws with OpenGL: {}", WgpuDevice.NAME, problem);
	}

	/** Whether the window was opened for this renderer. */
	public static boolean isUsed() {
		return library != null;
	}

	/** Only if {@link #isUsed()}. */
	public static GpuDevice createDevice(long window, ShaderSource shaders) {
		if (library == null) {
			throw new IllegalStateException("The window belongs to OpenGL");
		}
		device = new WgpuDevice(library, shaders, window);
		return device;
	}

	/** Shows the finished picture, if this is the renderer that has it. */
	public static boolean present() {
		if (device == null) {
			return false;
		}
		device.createCommandEncoder().submit();
		device.surface().present();
		return true;
	}

	/** Returns false if somebody else has to do it. */
	public static boolean setVsync(boolean isWanted) {
		if (device == null) {
			return false;
		}
		device.surface().setVsync(isWanted);
		return true;
	}
}
