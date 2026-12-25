package io.github.dpotentt.potentclient.renderer;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.device.GpuSurface;
import com.mojang.renderpearl.api.pipeline.BlendFactor;
import com.mojang.renderpearl.api.pipeline.BlendOp;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.renderpearl.api.pipeline.PolygonMode;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.ShaderType;
//? if >=26.4
import com.mojang.renderpearl.api.pipeline.StencilTest;
//? end
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.AddressMode;
import com.mojang.renderpearl.api.textures.FilterMode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Constants travel to Rust as their position in the enum. This finds out when Mojang has changed one of them. The
 * tests of {@code renderer/core} compare the same file with the list in Rust.
 */
final class ConstantsTest {
	private static final Path SHARED = Path.of("..", "renderer", "constants.json");

	@Test
	void bothSidesHaveTheSameConstants() throws IOException {
		Map<String, List<String>> expected = new Gson().fromJson(Files.readString(SHARED), new TypeToken<>() { });
		Map<String, List<String>> found = Stream.of(GpuFormat.class, ShaderType.class, UniformType.class,
				PrimitiveTopology.class, PolygonMode.class, CompareOp.class,
				//? if >=26.4
				StencilTest.Op.class,
				//? end
				BlendFactor.class, BlendOp.class, IndexType.class, AddressMode.class, FilterMode.class, GpuSurface.PresentMode.class)
				.collect(Collectors.toMap(ConstantsTest::nameOf, ConstantsTest::names, (a, b) -> a, LinkedHashMap::new));
		found.put("Command", Arrays.stream(Command.values()).map(ConstantsTest::asInRust).toList());
		//? if <=26.3
		//- // The first version with a stencil and with passes in several steps is 26.4.
		//- expected.remove("StencilTest.Op");
		//- expected.computeIfPresent("UniformType", (name, all) -> all.subList(0, all.indexOf("INPUT_ATTACHMENT")));
		//? end
		assertEquals(expected, found);
	}

	private static String nameOf(Class<?> type) {
		Class<?> outer = type.getDeclaringClass();
		return outer == null ? type.getSimpleName() : outer.getSimpleName() + "." + type.getSimpleName();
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
