package io.github.dpotentt.potentclient.renderer;

import static java.lang.foreign.ValueLayout.JAVA_BOOLEAN;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import io.github.dpotentt.potentclient.natives.NativeLibrary;
import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.nio.ByteBuffer;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;

/** Makes {@link ShaderCode} of the game's shaders with Google's shaderc. Newer versions of the game bring it along. Here, it is in the mod's jar. */
@SuppressWarnings("restricted")
final class ShaderCompiler implements AutoCloseable {
	/** From shaderc.h. */
	private static final int VULKAN = 0, VERTEX_SHADER = 0, FRAGMENT_SHADER = 1, NOT_OPTIMISED = 0, SUCCESS = 0;
	private static final int VULKAN_1_2 = 1 << 22 | 2 << 12;

	private final SymbolLookup library;
	private final MethodHandle compile, releaseResult, bytes, length, status, message, releaseOptions, releaseCompiler;
	private final long compiler, options;

	/** @throws IOException if the library isn't there */
	ShaderCompiler() throws IOException {
		this.library = SymbolLookup.libraryLookup(NativeLibrary.shaderCompiler(), Arena.global());
		this.compile = this.function("compile_into_spv", JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_LONG);
		this.releaseResult = this.function("result_release", null, JAVA_LONG);
		this.bytes = this.function("result_get_bytes", JAVA_LONG, JAVA_LONG);
		this.length = this.function("result_get_length", JAVA_LONG, JAVA_LONG);
		this.status = this.function("result_get_compilation_status", JAVA_INT, JAVA_LONG);
		this.message = this.function("result_get_error_message", JAVA_LONG, JAVA_LONG);
		this.releaseOptions = this.function("compile_options_release", null, JAVA_LONG);
		this.releaseCompiler = this.function("compiler_release", null, JAVA_LONG);

		MethodHandle newCompiler = this.function("compiler_initialize", JAVA_LONG), newOptions = this.function("compile_options_initialize", JAVA_LONG);
		MethodHandle target = this.function("compile_options_set_target_env", null, JAVA_LONG, JAVA_INT, JAVA_INT);
		MethodHandle bind = this.function("compile_options_set_auto_bind_uniforms", null, JAVA_LONG, JAVA_BOOLEAN);
		MethodHandle map = this.function("compile_options_set_auto_map_locations", null, JAVA_LONG, JAVA_BOOLEAN);
		MethodHandle debug = this.function("compile_options_set_generate_debug_info", null, JAVA_LONG);
		MethodHandle optimise = this.function("compile_options_set_optimization_level", null, JAVA_LONG, JAVA_INT);
		this.compiler = NativeLibrary.run(() -> (long) newCompiler.invokeExact());
		this.options = NativeLibrary.run(() -> (long) newOptions.invokeExact());
		NativeLibrary.run(() -> {
			target.invokeExact(this.options, VULKAN, VULKAN_1_2);
			bind.invokeExact(this.options, true);
			map.invokeExact(this.options, true);
			// This keeps the names.
			debug.invokeExact(this.options);
			optimise.invokeExact(this.options, NOT_OPTIMISED);
			return 0;
		});
	}

	private MethodHandle function(String name, @Nullable MemoryLayout result, MemoryLayout... parameters) {
		return Linker.nativeLinker().downcallHandle(this.library.findOrThrow("shaderc_" + name),
				result == null ? FunctionDescriptor.ofVoid(parameters) : FunctionDescriptor.of(result, parameters));
	}

	/** @throws IllegalArgumentException with what the compiler doesn't like */
	ShaderCode compile(String name, String source, boolean isFragment) {
		ByteBuffer text = MemoryUtil.memUTF8(source, false), file = MemoryUtil.memUTF8(name), start = MemoryUtil.memUTF8("main");
		long result = 0;
		try {
			result = NativeLibrary.run(() -> (long) this.compile.invokeExact(this.compiler, MemoryUtil.memAddress(text), (long) text.remaining(),
					isFragment ? FRAGMENT_SHADER : VERTEX_SHADER, MemoryUtil.memAddress(file), MemoryUtil.memAddress(start), this.options));
			long done = result;
			if (NativeLibrary.run(() -> (int) this.status.invokeExact(done)) != SUCCESS) {
				throw new IllegalArgumentException(MemoryUtil.memUTF8(NativeLibrary.run(() -> (long) this.message.invokeExact(done))));
			}
			long code = NativeLibrary.run(() -> (long) this.bytes.invokeExact(done)), size = NativeLibrary.run(() -> (long) this.length.invokeExact(done));
			return new ShaderCode(MemoryUtil.memByteBuffer(code, Math.toIntExact(size)));
		} finally {
			release(this.releaseResult, result);
			MemoryUtil.memFree(text);
			MemoryUtil.memFree(file);
			MemoryUtil.memFree(start);
		}
	}

	private static void release(MethodHandle how, long what) {
		if (what != 0) {
			NativeLibrary.run(() -> {
				how.invokeExact(what);
				return 0;
			});
		}
	}

	@Override
	public void close() {
		release(this.releaseOptions, this.options);
		release(this.releaseCompiler, this.compiler);
	}
}
