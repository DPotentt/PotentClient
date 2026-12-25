package io.github.dpotentt.potentclient.renderer;

import com.mojang.blaze3d.GLFWErrorCapture;
import com.mojang.blaze3d.shaders.GpuDebugOptions;
import com.mojang.blaze3d.shaders.ShaderSource;
import com.mojang.blaze3d.systems.BackendCreationException;
import com.mojang.blaze3d.systems.GpuBackend;
import com.mojang.blaze3d.systems.GpuDevice;
import io.github.dpotentt.potentclient.natives.NativeException;
import io.github.dpotentt.potentclient.natives.NativeLibrary;
import java.io.IOException;
import org.jspecify.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * Offers Potent Client's renderer to the game, as one more way to draw next to Mojang's Vulkan and OpenGL renderers.
 * If it doesn't work on a computer, it says so with the exception that the game expects, and the game takes the next
 * one.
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
		throw failure(error == null ? "The window can't be opened" : "GLFW error 0x" + Integer.toHexString(error.error()),
				BackendCreationException.Reason.GLFW_ERROR, null);
	}

	@Override
	public GpuDevice createDevice(long window, ShaderSource shaders, GpuDebugOptions options, Runnable loadFirstShaders) throws BackendCreationException {
		if (!WgpuSurface.isPossible()) {
			throw failure("Can't draw into windows of " + WindowSystem.name(GLFW.glfwGetPlatform()), BackendCreationException.Reason.OTHER, null);
		}
		try {
			boolean allowSoftware = System.getProperty("renderpearl.vulkan.allowcpudevice") != null;
			RendererLibrary library = new RendererLibrary(NativeLibrary.load(), options.useValidationLayers(), allowSoftware);
			return new GpuDevice(new WgpuDevice(library, shaders), loadFirstShaders);
		} catch (NativeException e) {
			throw failure(e.getMessage(), switch (e.kind()) {
				case NO_GRAPHICS_CARD -> BackendCreationException.Reason.VULKAN_NO_DEVICE;
				case MISSING_FEATURES -> BackendCreationException.Reason.VULKAN_MISSING_FEATURE;
				default -> BackendCreationException.Reason.OTHER;
			}, e);
		} catch (IOException | IllegalArgumentException e) {
			// The library isn't there, or the operating system doesn't want to load it.
			throw failure(e.getMessage(), BackendCreationException.Reason.OTHER, e);
		}
	}

	private static BackendCreationException failure(@Nullable String text, BackendCreationException.Reason reason, @Nullable Exception cause) {
		problem = text == null ? "unknown" : text;
		BackendCreationException failure = new BackendCreationException(problem, reason);
		if (cause != null) {
			failure.initCause(cause);
		}
		return failure;
	}
}
