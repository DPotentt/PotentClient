package io.github.dpotentt.potentclient.renderer;

import com.mojang.blaze3d.GLFWErrorCapture;
import com.mojang.blaze3d.shaders.GpuDebugOptions;
import com.mojang.blaze3d.shaders.ShaderSource;
import com.mojang.blaze3d.systems.BackendCreationException;
import com.mojang.blaze3d.systems.GpuBackend;
import com.mojang.blaze3d.systems.GpuDevice;
import io.github.dpotentt.potentclient.PotentClient;
import io.github.dpotentt.potentclient.natives.NativeException;
import io.github.dpotentt.potentclient.natives.NativeLibrary;
import java.io.IOException;
import org.jspecify.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * Offers Potent Client's renderer to the game, as one more way to draw next to Mojang's OpenGL renderer. If it doesn't work on a computer,
 * it says so with the exception that the game expects, and the game takes the next one.
 */
public final class WgpuBackend implements GpuBackend {
	/** The launcher sets this Java property to {@code wgpu} if the player wants this renderer. */
	private static final String PROPERTY = "potent.renderer";

	private static @Nullable String problem;

	/** Why the renderer isn't used although the player wants it, or null. */
	public static @Nullable String problem() {
		return problem;
	}

	/** Puts this renderer in front of Mojang's if the player wants it. */
	public static GpuBackend[] inFrontOf(GpuBackend[] others) {
		if (!"wgpu".equals(System.getProperty(PROPERTY))) {
			return others;
		}
		String mod = OpenGlMods.find();
		if (mod != null) {
			problem = "the mod " + mod + " needs OpenGL";
			PotentClient.LOG.warn("{} isn't used: {}", WgpuDevice.NAME, problem);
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
	public void setWindowHints() {
		// The window must not belong to OpenGL.
		GLFW.glfwWindowHint(GLFW.GLFW_CLIENT_API, GLFW.GLFW_NO_API);
	}

	@Override
	public void handleWindowCreationErrors(GLFWErrorCapture.@Nullable Error error) throws BackendCreationException {
		throw failure(error == null ? "The window can't be opened" : "GLFW error 0x" + Integer.toHexString(error.error()), null);
	}

	/** The interface of the game doesn't announce the exception, although the game waits for it. */
	@Override
	public GpuDevice createDevice(long window, ShaderSource shaders, GpuDebugOptions options) {
		try {
			return create(window, shaders, options);
		} catch (BackendCreationException e) {
			throw undeclared(e);
		}
	}

	@SuppressWarnings("unchecked")
	private static <E extends Exception> RuntimeException undeclared(Exception problem) throws E {
		throw (E) problem;
	}

	private static GpuDevice create(long window, ShaderSource shaders, GpuDebugOptions options) throws BackendCreationException {
		if (!WgpuSurface.isPossible()) {
			throw failure("Can't draw into windows of " + WindowSystem.name(GLFW.glfwGetPlatform()), null);
		}
		RendererLibrary library = null;
		try {
			boolean allowSoftware = System.getProperty("renderpearl.vulkan.allowcpudevice") != null;
			library = new RendererLibrary(NativeLibrary.load(), options.useLabels(), allowSoftware);
			return new GpuDevice(new WgpuDevice(library, shaders, window));
		} catch (NativeException | IOException | IllegalArgumentException e) {
			// There is no graphics card for it, or the library isn't there, or the operating system doesn't want to load it.
			if (library != null) {
				library.close();
			}
			throw failure(e.getMessage(), e);
		}
	}

	private static BackendCreationException failure(@Nullable String text, @Nullable Exception cause) {
		problem = text == null ? "unknown" : text;
		BackendCreationException failure = new BackendCreationException(problem);
		if (cause != null) {
			failure.initCause(cause);
		}
		return failure;
	}
}
