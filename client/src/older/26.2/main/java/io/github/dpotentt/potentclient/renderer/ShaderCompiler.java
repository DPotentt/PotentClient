package io.github.dpotentt.potentclient.renderer;

import java.nio.ByteBuffer;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.util.shaderc.Shaderc;

/** Makes {@link ShaderCode} of the game's shaders. The game has the same compiler for its own Vulkan renderer. */
final class ShaderCompiler implements AutoCloseable {
	private static final int VULKAN_1_2 = 1 << 22 | 2 << 12;

	private final long compiler = Shaderc.shaderc_compiler_initialize();
	private final long options = Shaderc.shaderc_compile_options_initialize();

	ShaderCompiler() {
		Shaderc.shaderc_compile_options_set_target_env(this.options, Shaderc.shaderc_target_env_vulkan, VULKAN_1_2);
		Shaderc.shaderc_compile_options_set_auto_bind_uniforms(this.options, true);
		Shaderc.shaderc_compile_options_set_auto_map_locations(this.options, true);
		// This keeps the names.
		Shaderc.shaderc_compile_options_set_generate_debug_info(this.options);
		Shaderc.shaderc_compile_options_set_optimization_level(this.options, Shaderc.shaderc_optimization_level_zero);
	}

	/** @throws IllegalArgumentException with what the compiler doesn't like */
	ShaderCode compile(String name, String source, boolean isFragment) {
		ByteBuffer text = MemoryUtil.memUTF8(source, false), file = MemoryUtil.memUTF8(name), start = MemoryUtil.memUTF8("main");
		long result = 0;
		try {
			result = Shaderc.shaderc_compile_into_spv(this.compiler, text, isFragment ? Shaderc.shaderc_fragment_shader : Shaderc.shaderc_vertex_shader,
					file, start, this.options);
			ByteBuffer code = Shaderc.shaderc_result_get_bytes(result);
			if (Shaderc.shaderc_result_get_compilation_status(result) != Shaderc.shaderc_compilation_status_success || code == null) {
				throw new IllegalArgumentException(Shaderc.shaderc_result_get_error_message(result));
			}
			return new ShaderCode(code);
		} finally {
			Shaderc.shaderc_result_release(result);
			MemoryUtil.memFree(text);
			MemoryUtil.memFree(file);
			MemoryUtil.memFree(start);
		}
	}

	@Override
	public void close() {
		Shaderc.shaderc_compile_options_release(this.options);
		Shaderc.shaderc_compiler_release(this.compiler);
	}
}
