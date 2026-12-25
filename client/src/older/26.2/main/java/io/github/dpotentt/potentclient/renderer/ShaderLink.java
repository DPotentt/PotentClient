package io.github.dpotentt.potentclient.renderer;

//? if >=26.2
import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.pipeline.BindGroupLayout;
//? end
import com.mojang.blaze3d.pipeline.RenderPipeline;
//? if >=26.2
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
//? else
//- import com.mojang.blaze3d.textures.TextureFormat;
//? end
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.IntStream;
import org.jspecify.annotations.Nullable;

/** Brings together what the two shaders of a pipeline call by names: with each other, with the game's buffers and with its textures. */
final class ShaderLink {
	/** In the order of the numbers in {@code renderer/constants.json}. */
	enum Kind {
		TEXTURE,
		BLOCK,
		TEXELS
	}

	/** @param format what is in a buffer that is read like a texture */
	//? if >=26.2
	record Resource(String name, Kind kind, @Nullable GpuFormat format) {
	//? else
	//- record Resource(String name, Kind kind, @Nullable TextureFormat format) {
	//? end
	}

	final ShaderCode vertex, fragment;
	/** The place in the list is the number. */
	final List<Resource> resources = new ArrayList<>();
	/** The numbers of textures that the shaders use although the pipeline doesn't have them. OpenGL takes the first texture for them. */
	private final List<Integer> forgotten = new ArrayList<>();

	/** @throws IllegalArgumentException if they don't fit */
	ShaderLink(RenderPipeline pipeline, ShaderCode vertex, ShaderCode fragment) {
		this.vertex = vertex;
		this.fragment = fragment;
		//? if >=26.2
		for (String name : BindGroupLayout.flattenSamplers(pipeline.getBindGroupLayouts())) {
		//? else
		//- for (String name : pipeline.getSamplers()) {
		//? end
			this.add(new Resource(name, Kind.TEXTURE, null), code -> code.textures);
		}
		//? if >=26.2
		for (BindGroupLayout.UniformDescription uniform : BindGroupLayout.flattenUniforms(pipeline.getBindGroupLayouts())) {
			switch (uniform.type()) {
				case UNIFORM_BUFFER -> this.add(new Resource(uniform.name(), Kind.BLOCK, null), code -> code.blocks);
				case TEXEL_BUFFER -> this.add(new Resource(uniform.name(), Kind.TEXELS, uniform.gpuFormat()), code -> code.texels);
		//? else
		//- for (RenderPipeline.UniformDescription uniform : pipeline.getUniforms()) {
		//- 	switch (uniform.type()) {
		//- 		case UNIFORM_BUFFER -> this.add(new Resource(uniform.name(), Kind.BLOCK, null), code -> code.blocks);
		//- 		case TEXEL_BUFFER -> this.add(new Resource(uniform.name(), Kind.TEXELS, uniform.textureFormat()), code -> code.texels);
		//? end
			}
		}
		//? if <=26.1.2
		//- // These are always there, so not every pipeline of the game says that it wants them.
		//- for (String name : List.of("Projection", "Lighting", "Fog", "Globals")) {
		//- 	if (this.resources.stream().noneMatch(resource -> resource.name.equals(name))) {
		//- 		this.add(new Resource(name, Kind.BLOCK, null), code -> code.blocks);
		//- 	}
		//- }
		//? end
		//? if <=26.1.2
		//- for (ShaderCode code : List.of(vertex, fragment)) {
		//- 	code.textures.forEach((name, texture) -> {
		//- 		if (texture.isUsed && this.resources.stream().noneMatch(resource -> resource.name.equals(name))) {
		//- 			this.forgotten.add(this.resources.size());
		//- 			this.add(new Resource(name, Kind.TEXTURE, null), all -> all.textures);
		//- 		}
		//- 	});
		//- }
		//? end
		for (ShaderCode code : List.of(vertex, fragment)) {
			this.check(code.textures);
			this.check(code.blocks);
			this.check(code.texels);
		}
		Map<String, Integer> corners = new HashMap<>();
		int location = 0;
		//? if >=26.2
		for (VertexFormat format : pipeline.getVertexFormatBindings()) {
			if (format != null) {
				for (VertexFormatElement element : format.getElements()) {
					// A matrix has one element for each column, all with the same name.
					corners.putIfAbsent(element.name(), location++);
				}
			}
		}
		//? else
		//- for (String name : pipeline.getVertexFormat().getElementAttributeNames()) {
		//- 	corners.put(name, location++);
		//- }
		//? end
		vertex.inputs.forEach((name, input) -> input.setNumber(found(corners.get(name), "a vertex has no " + name)));
		fragment.inputs.forEach((name, input) -> input.setNumber(found(vertex.outputs.get(name), "the vertex shader has no " + name).number()));
	}

	/** If a shader uses it. */
	private void add(Resource resource, Function<ShaderCode, Map<String, ShaderCode.Named>> group) {
		ShaderCode.Named first = group.apply(this.vertex).get(resource.name), second = group.apply(this.fragment).get(resource.name);
		if (first == null && second == null) {
			return;
		}
		if (first != null) {
			first.setNumber(this.resources.size());
		}
		if (second != null) {
			second.setNumber(this.resources.size());
		}
		this.resources.add(resource);
	}

	private void check(Map<String, ShaderCode.Named> group) {
		for (String name : group.keySet()) {
			if (!group.get(name).isUsed) {
				continue;
			}
			found(this.resources.stream().filter(resource -> resource.name.equals(name)).findAny().orElse(null), "the game gives it no " + name);
		}
	}

	private static <T> T found(@Nullable T value, String problem) {
		if (value == null) {
			throw new IllegalArgumentException(problem);
		}
		return value;
	}

	Map<String, int[]> names() {
		Map<String, int[]> names = new HashMap<>();
		for (int i = 0; i < this.resources.size(); i++) {
			if (!this.forgotten.contains(i)) {
				names.put(this.resources.get(i).name, new int[] {i});
			}
		}
		if (!this.forgotten.isEmpty()) {
			Resource first = found(this.resources.stream().filter(resource -> resource.kind == Kind.TEXTURE && names.containsKey(resource.name))
					.findFirst().orElse(null), "the game gives it no textures");
			names.compute(first.name, (name, own) -> IntStream.concat(IntStream.of(own), this.forgotten.stream().mapToInt(i -> i)).toArray());
		}
		return names;
	}
}
