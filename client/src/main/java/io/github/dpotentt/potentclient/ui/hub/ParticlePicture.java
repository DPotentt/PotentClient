package io.github.dpotentt.potentclient.ui.hub;

import com.google.gson.JsonObject;
import io.github.dpotentt.potentclient.features.GreyParticles;
import io.github.dpotentt.potentclient.features.ParticleStyle;
import io.github.dpotentt.potentclient.features.Particles;
import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.data.AtlasIds;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.util.ARGB;
import net.minecraft.util.GsonHelper;
import net.minecraft.util.Util;

/** What a particle looks like in the menu: its own pictures from the game or the resource pack, in the colour that it has or will have. */
final class ParticlePicture {
	/** How long each of its pictures is shown. */
	private static final int FRAME = 90;
	/** The pictures of these are smallest at first. */
	private static final Set<String> GROWING = Set.of("explosion", "sonic_boom", "sweep_attack", "gust", "small_gust", "soul", "sculk_soul", "portal", "reverse_portal");
	/** Only a dot in the middle of its picture, which could hardly be seen in the menu. */
	private static final String DOT = "generic_0";
	private static final int DOT_LARGER = 3;
	private static final Set<String> BLOCKS = Set.of(Particles.BREAKING, Particles.MINING, "block", "block_crumble", "dust_pillar", "block_marker");
	private static final int WATER = 0xFF334CFF;
	private static final int LAVA = 0xFFFF4915;
	private static final int HONEY = 0xFF9F8215;
	private static final int TEAR = 0xFF8308E3;
	/** Many pictures are white, and the game gives them their colour. Those that can have any have a typical one here. */
	private static final Map<String, Integer> COLORS = Map.ofEntries(
			Map.entry("smoke", 0xFF4A4A4A), Map.entry("large_smoke", 0xFF4A4A4A), Map.entry("squid_ink", 0xFF3A3A44), Map.entry("glow_squid_ink", 0xFF33E6B0),
			Map.entry("ash", 0xFF7E7B80), Map.entry("mycelium", 0xFF8A8590), Map.entry("crimson_spore", 0xFFE66680), Map.entry("warped_spore", 0xFF3A3AA0),
			Map.entry("underwater", 0xFF6666B3), Map.entry("dolphin", 0xFF4C80FF), Map.entry("portal", 0xFFB24DE6), Map.entry("reverse_portal", 0xFFB24DE6),
			Map.entry("dragon_breath", 0xFFC83CE0), Map.entry("witch", 0xFFE000E0), Map.entry("dust", 0xFFFF1A1A), Map.entry("dust_color_transition", 0xFF39D6E0),
			Map.entry("note", 0xFF6BE61A), Map.entry("composter", 0xFF6BE66B), Map.entry("happy_villager", 0xFF6BE66B), Map.entry("totem_of_undying", 0xFFB8C832),
			Map.entry("effect", 0xFF5BB8FF), Map.entry("instant_effect", 0xFFF85A5A), Map.entry("entity_effect", 0xFF5BB8FF), Map.entry("sneeze", 0xFF38FF87),
			Map.entry("falling_dust", 0xFFDBCFA3), Map.entry("tinted_leaves", 0xFF6BAA3A), Map.entry("trail", 0xFFFC7812), Map.entry("scrape", 0xFF4A9482),
			Map.entry("wax_on", 0xFFE88C14), Map.entry("glow", 0xFF99FFCC), Map.entry("firework", 0xFFFFD75A),
			Map.entry("dripping_water", WATER), Map.entry("falling_water", WATER), Map.entry("dripping_dripstone_water", WATER), Map.entry("falling_dripstone_water", WATER),
			Map.entry("dripping_lava", LAVA), Map.entry("falling_lava", LAVA), Map.entry("landing_lava", LAVA), Map.entry("dripping_dripstone_lava", LAVA),
			Map.entry("falling_dripstone_lava", LAVA), Map.entry("dripping_honey", HONEY), Map.entry("falling_honey", HONEY), Map.entry("landing_honey", HONEY),
			Map.entry("dripping_obsidian_tear", TEAR), Map.entry("falling_obsidian_tear", TEAR), Map.entry("landing_obsidian_tear", TEAR),
			Map.entry("falling_nectar", 0xFFEBC8B8), Map.entry("falling_spore_blossom", 0xFF528038), Map.entry("spore_blossom_air", 0xFF528038));

	private final Particles.One one;
	private final List<TextureAtlasSprite> sprites;
	private final boolean isGrowing;

	ParticlePicture(Particles.One one) {
		this.one = one;
		this.isGrowing = GROWING.contains(one.id());
		this.sprites = find(one.id());
	}

	private static List<TextureAtlasSprite> find(String name) {
		Minecraft game = Minecraft.getInstance();
		if (BLOCKS.contains(name)) {
			return List.of(game.getAtlasManager().getAtlasOrThrow(AtlasIds.BLOCKS).getSprite(Identifier.withDefaultNamespace("block/dirt")));
		}
		Identifier id = Identifier.tryParse(name);
		Resource file = id == null ? null : game.getResourceManager().getResource(id.withPath(path -> "particles/" + path + ".json")).orElse(null);
		if (file == null) {
			return List.of();
		}
		List<TextureAtlasSprite> found = new ArrayList<>();
		TextureAtlas atlas = game.getAtlasManager().getAtlasOrThrow(AtlasIds.PARTICLES);
		try (Reader reader = file.openAsReader()) {
			JsonObject description = GsonHelper.parse(reader);
			GsonHelper.getAsJsonArray(description, "textures").forEach(texture -> found.add(atlas.getSprite(Identifier.parse(texture.getAsString()))));
		} catch (IOException | RuntimeException e) {
			// The game has said already what is wrong with this resource pack, and only the picture is missing here.
			return List.of();
		}
		return found;
	}

	/** One picture that stands for it. @param size how high and wide it can be */
	void draw(Canvas canvas, float centerX, float centerY, float size, float opacity) {
		int at = this.isGrowing ? this.sprites.size() / 3 : 0;
		this.draw(canvas, centerX, centerY, size, opacity, at);
	}

	/** All of its pictures one after the other, as large as the player wants it. */
	void play(Canvas canvas, float centerX, float centerY, float size, float opacity) {
		this.draw(canvas, centerX, centerY, size, opacity, this.sprites.isEmpty() ? 0 : (int) (Util.getMillis() / FRAME % this.sprites.size()));
	}

	private void draw(Canvas canvas, float centerX, float centerY, float size, float opacity, int at) {
		int chosen = this.one.color();
		if (this.sprites.isEmpty()) {
			canvas.icon(this.one.id().startsWith("item") ? Icon.CUBE : Icon.SPARK, centerX, centerY, Math.max(8, size * 0.9f),
					Palette.fade(chosen == 0 ? Palette.MUTED : chosen, opacity));
			return;
		}
		TextureAtlasSprite sprite = this.sprites.get(at);
		boolean isDot = sprite.contents().name().getPath().endsWith(DOT);
		int color = COLORS.getOrDefault(this.one.id(), Palette.WHITE);
		if (chosen != 0) {
			sprite = GreyParticles.of(sprite);
			color = ParticleStyle.tint(Palette.WHITE, chosen);
		}
		int pixels = Math.max(1, Math.round(isDot ? size * DOT_LARGER : size));
		canvas.move(centerX - pixels / 2f, centerY - pixels / 2f);
		canvas.graphics().blitSprite(GuiPipeline.TEXTURED, sprite, 0, 0, pixels, pixels, ARGB.multiply(color, ARGB.white(opacity)));
		canvas.moveBack();
	}
}
