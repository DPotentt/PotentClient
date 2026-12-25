package io.github.dpotentt.potentclient.renderer;

//? if >=26.2
import com.mojang.blaze3d.PrimitiveTopology;
//? end
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.preprocessor.GlslPreprocessor;
import com.mojang.blaze3d.shaders.ShaderSource;
import com.mojang.blaze3d.shaders.ShaderType;
//? if <=26.1.2
//- import com.mojang.blaze3d.vertex.VertexFormat;
//? end
import io.github.dpotentt.potentclient.PotentClient;
import io.github.dpotentt.potentclient.natives.NativeException;
//? if <=26.1.2
//- import java.io.IOException;
//? end
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
//? if <=26.1.2
//- import java.util.regex.Pattern;
//? end
import net.minecraft.client.renderer.ShaderDefines;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;

/** Everything that the game has drawn with so far. In these versions, the renderer has to compile and keep it itself. */
final class Pipelines {
	/** In Vulkan, the first two have other names. The last one means something there, and older shaders use it as a name of their own. */
	private static final ShaderDefines VULKAN = ShaderDefines.builder().define("gl_VertexID", "gl_VertexIndex")
			.define("gl_InstanceID", "gl_InstanceIndex").define("sampler", "gameSampler").build();

	//? if <=26.1.2
	//- private static final Pattern MAIN = Pattern.compile("\\bvoid\\s+main\\s*\\(\\s*(?:void\\s*)?\\)");
	//- /** What the game draws is between -1 and 1 from front to back, as OpenGL wants it, and all other graphics cards want 0 to 1. */
	//- private static final String DEPTH = """
	//-
	//- 		void main() {
	//- 			potentMain();
	//- 			gl_Position.z = (gl_Position.z + gl_Position.w) * 0.5;
	//- 		}
	//- 		""";
	//-
	//? end
	private record ShaderKey(Identifier id, ShaderType type, ShaderDefines defines) {
	}

	private final WgpuDevice device;
	private final ShaderSource usualSource;
	private final ShaderCompiler compiler;
	private final Map<ShaderKey, ShaderCode> shaders = new HashMap<>();
	private final Map<RenderPipeline, WgpuPipeline> pipelines = new IdentityHashMap<>();

	Pipelines(WgpuDevice device, ShaderSource usualSource) {
		this.device = device;
		this.usualSource = usualSource;
		//? if >=26.2
		this.compiler = new ShaderCompiler();
		//? else
		//- try {
		//- 	this.compiler = new ShaderCompiler();
		//- } catch (IOException e) {
		//- 	throw new IllegalArgumentException("The compiler for shaders can't be used: " + e.getMessage(), e);
		//- }
		//? end
	}

	WgpuPipeline get(RenderPipeline pipeline, @Nullable ShaderSource source) {
		WgpuPipeline known = this.pipelines.get(pipeline);
		if (known == null) {
			known = this.create(pipeline, source == null ? this.usualSource : source);
			this.pipelines.put(pipeline, known);
		}
		return known;
	}

	private WgpuPipeline create(RenderPipeline pipeline, ShaderSource source) {
		try {
			ShaderCode vertex = this.shader(pipeline.getVertexShader(), ShaderType.VERTEX, pipeline.getShaderDefines(), source);
			ShaderCode fragment = this.shader(pipeline.getFragmentShader(), ShaderType.FRAGMENT, pipeline.getShaderDefines(), source);
			ShaderLink link = new ShaderLink(pipeline, vertex, fragment);
			try (PacketWriter data = PipelineWriter.write(pipeline, link)) {
				return new WgpuPipeline(this.device, this.device.library().createPipeline(data.address(), data.length()),
						//? if >=26.2
						pipeline.getPrimitiveTopology() == PrimitiveTopology.TRIANGLE_FAN, link.names());
						//? else
						//- pipeline.getVertexFormatMode() == VertexFormat.Mode.TRIANGLE_FAN, link.names());
						//? end
			}
		} catch (NativeException | IllegalArgumentException e) {
			PotentClient.LOG.error("The renderer can't use the pipeline {}: {}", pipeline.getLocation(), e.getMessage());
			if (WgpuDevice.STRICT) {
				throw e;
			}
			return new WgpuPipeline(this.device, 0, false, Map.of());
		}
	}

	private ShaderCode shader(Identifier id, ShaderType type, ShaderDefines defines, ShaderSource source) {
		ShaderKey key = new ShaderKey(id, type, defines);
		ShaderCode known = this.shaders.get(key);
		if (known == null) {
			String text = source.get(id, type);
			if (text == null) {
				throw new IllegalArgumentException("There is no " + type.getName() + " shader " + id);
			}
			//? if <=26.1.2
			//- if (type == ShaderType.VERTEX) {
			//- 	text = MAIN.matcher(text).replaceFirst("void potentMain()") + DEPTH;
			//- }
			//? end
			known = this.compiler.compile(id.toString(), GlslPreprocessor.injectDefines(GlslPreprocessor.injectDefines(text, defines), VULKAN),
					type == ShaderType.FRAGMENT);
			this.shaders.put(key, known);
		}
		return known;
	}

	/** The game has new shaders. What was drawn before is still drawn with the old ones. */
	void forget() {
		this.pipelines.values().forEach(WgpuPipeline::close);
		this.pipelines.clear();
		this.shaders.values().forEach(ShaderCode::close);
		this.shaders.clear();
	}

	void close() {
		this.forget();
		this.compiler.close();
	}
}
