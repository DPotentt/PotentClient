package io.github.dpotentt.potentclient.renderer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
//? if >=26.2
import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.IndexType;
import com.mojang.blaze3d.PrimitiveTopology;
import com.mojang.blaze3d.platform.BlendFactor;
import com.mojang.blaze3d.platform.BlendOp;
//? else
//- import com.mojang.blaze3d.platform.DestFactor;
//- import com.mojang.blaze3d.platform.SourceFactor;
//- import com.mojang.blaze3d.vertex.VertexFormat;
//? end
//? if >=26.1
import com.mojang.blaze3d.platform.CompareOp;
//? end
import com.mojang.blaze3d.platform.PolygonMode;
import com.mojang.blaze3d.textures.AddressMode;
import com.mojang.blaze3d.textures.FilterMode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * Constants travel to Rust as their position in the enum. The list has those of the newest Minecraft, and this finds out
 * whether the ones that this version has are at the same places. {@link PipelineWriter} and {@code Formats} translate all others.
 */
final class ConstantsTest {
	private static final Path SHARED = Path.of("..", "renderer", "constants.json");

	private final Map<String, List<String>> inRust = read();

	@Test
	void theGamesConstantsAreAtTheSamePlaces() {
		//? if >=26.2
		this.same("GpuFormat", GpuFormat.class);
		this.same("PrimitiveTopology", PrimitiveTopology.class);
		this.same("BlendFactor", BlendFactor.class);
		this.same("BlendOp", BlendOp.class);
		this.same("IndexType", IndexType.class);
		//? else
		//- this.same("PrimitiveTopology", VertexFormat.Mode.class);
		//- this.same("BlendFactor", SourceFactor.class);
		//- assertEquals(this.inRust.get("BlendFactor").stream().filter(name -> !name.equals("SRC_ALPHA_SATURATE")).toList(), names(DestFactor.class));
		//- this.same("IndexType", VertexFormat.IndexType.class);
		//? end
		//? if >=26.1
		this.same("CompareOp", CompareOp.class);
		//? end
		this.same("PolygonMode", PolygonMode.class);
		this.same("AddressMode", AddressMode.class);
		this.same("FilterMode", FilterMode.class);
	}

	@Test
	void ourOwnAreTheSame() {
		assertEquals(this.inRust.get("Command"), Arrays.stream(Command.values()).map(ConstantsTest::asInRust).toList());
		List<String> uniforms = this.inRust.get("UniformType");
		assertTrue(uniforms.get(ShaderLink.Kind.TEXTURE.ordinal()).equals("COMBINED_IMAGE_SAMPLER"));
		assertTrue(uniforms.get(ShaderLink.Kind.BLOCK.ordinal()).equals("UNIFORM_BUFFER"));
		assertTrue(uniforms.get(ShaderLink.Kind.TEXELS.ordinal()).equals("TEXEL_BUFFER"));
	}

	private void same(String name, Class<? extends Enum<?>> type) {
		assertEquals(this.inRust.get(name), names(type), name);
	}

	private static Map<String, List<String>> read() {
		try {
			return new Gson().fromJson(Files.readString(SHARED), new TypeToken<>() { });
		} catch (IOException e) {
			throw new AssertionError(e);
		}
	}

	private static List<String> names(Class<? extends Enum<?>> type) {
		return Arrays.stream(type.getEnumConstants()).map(Enum::name).toList();
	}

	/** {@code COPY_BUFFER} becomes {@code CopyBuffer}. */
	private static String asInRust(Command command) {
		return Arrays.stream(command.name().split("_"))
				.map(word -> word.charAt(0) + word.substring(1).toLowerCase(Locale.ROOT))
				.collect(Collectors.joining());
	}
}
