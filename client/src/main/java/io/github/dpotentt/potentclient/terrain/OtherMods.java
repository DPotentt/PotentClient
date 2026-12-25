package io.github.dpotentt.potentclient.terrain;

//? if >=26.1
import com.mojang.blaze3d.vertex.QuadInstance;
//? end
//? if >=26.4
import com.mojang.blaze3d.vertex.SectionBufferBuilder;
//? else
//- import com.mojang.blaze3d.vertex.BufferBuilder;
//? end
import java.lang.reflect.Method;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
//? if >=26.1
import net.minecraft.client.renderer.block.BlockModelLighter;
//? else
//- import net.minecraft.client.renderer.ItemBlockRenderTypes;
//- import net.minecraft.client.renderer.LightTexture;
//- import net.minecraft.client.renderer.block.BlockRenderDispatcher;
//? end
import net.minecraft.client.renderer.block.FluidRenderer;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.block.dispatch.SingleVariant;
import net.minecraft.client.renderer.block.dispatch.WeightedVariants;
import net.minecraft.client.renderer.block.dispatch.multipart.MultiPartModel;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.client.renderer.chunk.SectionCopy;
import net.minecraft.client.renderer.chunk.VisGraph;
import net.minecraft.client.resources.model.SimpleModelWrapper;
//? if >=26.1
import net.minecraft.util.LightCoordsUtil;
//? end
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HalfTransparentBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.transformer.meta.MixinMerged;

/**
 * What other mods have changed about the terrain. Rust only knows how the game does it, so wherever a mod has other ideas, the
 * game's own code does the work, with everything that the mod has done to it.
 */
final class OtherMods {
	/** Everything whose work Rust does. */
	private static final List<Class<?>> REPLACED = List.of(SectionCompiler.class, SectionBufferBuilder.class,
			//? if >=26.1
			QuadInstance.class, BlockModelLighter.class, LightCoordsUtil.class,
			//? else
			//- BlockRenderDispatcher.class, ItemBlockRenderTypes.class, LightTexture.class,
			//? end
			ModelBlockRenderer.class, FluidRenderer.class, VisGraph.class,
			RenderSectionRegion.class, SectionCopy.class, SingleVariant.class, WeightedVariants.class, MultiPartModel.class, SimpleModelWrapper.class);
	/**
	 * Fabric API changes the game only where another mod wants something from it, which is found out for each block. Its own
	 * way of calculating light, Rust knows as well.
	 */
	private static final List<String> HARMLESS = List.of("io.github.dpotentt.potentclient.", "net.fabricmc.fabric.mixin.");
	//? if >=26.4
	private static final String FABRIC_LIGHT_MIXIN = "net.fabricmc.fabric.mixin.client.indigo.renderer.SectionCompilerMixin";
	//? elif >=26.1
	//- // It lets another mod do the work if there is one for it.
	//- private static final String FABRIC_LIGHT_MIXIN = "net.fabricmc.fabric.mixin.client.renderer.block.render.SectionCompilerMixin";
	//- private static final String FABRIC_WORKERS = "net.fabricmc.fabric.api.client.renderer.v1.Renderer";
	//? else
	//- private static final String FABRIC_LIGHT_MIXIN = "net.fabricmc.fabric.mixin.client.indigo.renderer.SectionCompilerMixin";
	//- private static final String FABRIC_WORKERS = "net.fabricmc.fabric.api.renderer.v1.Renderer";
	//? end
	private static final String FABRIC_LIGHT_SETTINGS = "net.fabricmc.fabric.impl.client.indigo.Indigo";

	/** The game's light and soft shadows come from Fabric API. */
	static final boolean FABRIC_LIGHT = mixins(SectionCompiler.class).contains(FABRIC_LIGHT_MIXIN);

	private static final String FLUIDS = "net.fabricmc.fabric.api.client.render.fluid.v1.FluidRenderingRegistry";
	//? if >=26.1
	private static final String COLOURS = "net.fabricmc.fabric.api.client.rendering.v1.BlockColorRegistry";
	//? end
	private static boolean unknownFabricApi;
	private static final @Nullable Method FLUID_RENDERER = find(FLUIDS, "getOverride", Fluid.class);
	private static final @Nullable Method IS_TRANSPARENT = find(FLUIDS, "isBlockTransparent", Block.class);
	//? if >=26.1
	private static final @Nullable Method COLOUR_FACTORY = find(COLOURS, "getFactory", BlockState.class);
	//? end

	private OtherMods() {
	}

	/** Without Fabric API, no mod can use this part of it. */
	private static @Nullable Method find(String type, String name, Class<?> parameter) {
		try {
			return Class.forName(type).getMethod(name, parameter);
		} catch (ClassNotFoundException e) {
			return null;
		} catch (NoSuchMethodException e) {
			unknownFabricApi = true;
			return null;
		}
	}

	private static @Nullable Object ask(@Nullable Method method, Object about) {
		try {
			//? if >=26.1
			return method == null ? null : method.invoke(null, about);
			//? else
			//- return method == null ? null : method.invoke(method.getDeclaringClass().getField("INSTANCE").get(null), about);
			//? end
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException("Fabric API doesn't answer", e);
		}
	}

	/** Everything that has added code to this class of the game. */
	private static Set<String> mixins(Class<?> type) {
		Set<String> mixins = new TreeSet<>();
		for (Method method : type.getDeclaredMethods()) {
			MixinMerged merged = method.getAnnotation(MixinMerged.class);
			if (merged != null) {
				mixins.add(merged.mixin());
			}
		}
		return mixins;
	}

	/** Fabric API's light has some settings in a file that hardly anybody knows. Rust does what it does without this file. */
	private static boolean hasUsualFabricLight() {
		try {
			//? if <=26.3
			//- if (!Class.forName(FABRIC_WORKERS).getMethod("get").invoke(null).getClass().getName().startsWith("net.fabricmc.fabric.impl.client.indigo.")) {
			//- 	return false;
			//- }
			//? end
			Class<?> settings = Class.forName(FABRIC_LIGHT_SETTINGS);
			return Set.of("HYBRID", "EMULATE").contains(settings.getField("AMBIENT_OCCLUSION_MODE").get(null).toString())
					&& settings.getField("FIX_SMOOTH_LIGHTING_OFFSET").getBoolean(null)
					&& settings.getField("FIX_MEAN_LIGHT_CALCULATION").getBoolean(null)
					&& settings.getField("FIX_EXTERIOR_VERTEX_LIGHTING").getBoolean(null);
		} catch (ReflectiveOperationException e) {
			return false;
		}
	}

	/** Says what has changed the game's code for the terrain itself, or null if nothing has. */
	static @Nullable String inTheWay() {
		if (unknownFabricApi || FABRIC_LIGHT && !hasUsualFabricLight()) {
			return "a version of Fabric API or settings of it that Potent Client doesn't know";
		}
		return REPLACED.stream().map(OtherMods::stranger).filter(Objects::nonNull).findFirst().orElse(null);
	}

	/** Something of another mod that has changed this class of the game, or null if there is nothing. */
	static @Nullable String stranger(Class<?> type) {
		return strangers(type).stream().findFirst().orElse(null);
	}

	/** The same, but only if it's about one of these methods. */
	static @Nullable String stranger(Class<?> type, String... methods) {
		return MixinFile.find(strangers(type), Set.of(methods));
	}

	private static List<String> strangers(Class<?> type) {
		return mixins(type).stream().filter(mixin -> HARMLESS.stream().noneMatch(mixin::startsWith)).toList();
	}

	static boolean draws(Fluid fluid) {
		return ask(FLUID_RENDERER, fluid) != null;
	}

	/** Whether water next to the block is drawn with its overlay picture. */
	static boolean hasOverlay(Block block) {
		return ask(IS_TRANSPARENT, block) instanceof Boolean transparent
				? transparent
				: block instanceof HalfTransparentBlock || block instanceof LeavesBlock;
	}

	static boolean colours(BlockState state) {
		//? if >=26.1
		return ask(COLOUR_FACTORY, state) != null;
		//? else
		//- // They all go to the game itself, which is asked for its colours anyway.
		//- return false;
		//? end
	}
}
