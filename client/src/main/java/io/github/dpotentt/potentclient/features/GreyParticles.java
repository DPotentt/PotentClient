package io.github.dpotentt.potentclient.features;

import com.mojang.serialization.MapCodec;
import io.github.dpotentt.potentclient.modules.Repainted;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.atlas.SpriteSource;
import net.minecraft.data.AtlasIds;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;

/**
 * Second pictures of all particles that have a colour of their own, such as flames and hearts, without that colour. A new colour is
 * multiplied with the picture, so without them a flame could never become blue. They are next to the game's own ones on the same
 * surface, which makes them as quick to draw.
 */
public final class GreyParticles implements SpriteSource {
	private static final String FOLDER = "potent_grey/";
	private static final FileToIdConverter FILES = new FileToIdConverter("textures/particle", ".png");

	private static final Map<TextureAtlasSprite, TextureAtlasSprite> FOUND = new IdentityHashMap<>();
	/** The resource packs are loaded again by other threads, and then there are other pictures. */
	private static volatile boolean outdated;

	@Override
	public void run(ResourceManager resources, Output output) {
		outdated = true;
		FILES.listMatchingResources(resources).forEach((file, resource) -> {
			Identifier id = grey(FILES.fileToId(file));
			output.add(id, loader -> {
				SpriteContents contents = loader.loadSprite(id, resource);
				if (contents != null) {
					Repainted.paint(contents.originalImage, -1);
				}
				return contents;
			});
		});
	}

	@Override
	public MapCodec<? extends SpriteSource> codec() {
		throw new UnsupportedOperationException("This isn't in any file");
	}

	private static Identifier grey(Identifier id) {
		return id.withPath(path -> FOLDER + path);
	}

	/** @return the same picture without colours, or this one if there is none, which is so for pieces of blocks and items */
	public static TextureAtlasSprite of(TextureAtlasSprite sprite) {
		if (outdated) {
			outdated = false;
			FOUND.clear();
		}
		return FOUND.computeIfAbsent(sprite, asked -> {
			TextureAtlas atlas = Minecraft.getInstance().getAtlasManager().getAtlasOrThrow(AtlasIds.PARTICLES);
			if (!asked.atlasLocation().equals(atlas.location())) {
				return asked;
			}
			Identifier id = grey(asked.contents().name());
			TextureAtlasSprite found = atlas.getSprite(id);
			return found.contents().name().equals(id) ? found : asked;
		});
	}
}
