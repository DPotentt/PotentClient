package io.github.dpotentt.potentclient.ui.draw;

import com.mojang.blaze3d.font.GlyphBitmap;
import com.mojang.blaze3d.font.GlyphInfo;
import com.mojang.blaze3d.font.TrueTypeGlyphProvider;
import com.mojang.blaze3d.font.UnbakedGlyph;
import io.github.dpotentt.potentclient.PotentClient;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntSet;
import java.nio.ByteBuffer;
import java.util.Objects;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GlyphSource;
import net.minecraft.client.gui.font.GlyphStitcher;
import net.minecraft.client.gui.font.glyphs.BakedGlyph;
import net.minecraft.client.gui.font.glyphs.EffectGlyph;
import net.minecraft.client.gui.font.glyphs.EmptyGlyph;
import net.minecraft.client.gui.font.glyphs.SpecialGlyphs;
import net.minecraft.client.gui.font.providers.FreeTypeUtil;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.util.RandomSource;
import org.jspecify.annotations.Nullable;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.util.freetype.FT_Face;
import org.lwjgl.util.freetype.FreeType;

/**
 * A font file in one size. The game's own font sets prepare every letter of a font at once; this one draws a
 * letter when it is first needed, so that opening a menu takes no noticeable time.
 */
final class Face implements Font.Provider, GlyphSource, AutoCloseable {
	/** Two faces may have the same size, but the game wants different names for their pictures. */
	private static int number;

	private final Font font = new Font(this);
	private final TrueTypeGlyphProvider letters;
	private final IntSet known;
	private final GlyphStitcher sheets;
	private final Int2ObjectMap<BakedGlyph> drawn = new Int2ObjectOpenHashMap<>();
	private final BakedGlyph nothing;
	private final @Nullable GlyphSource otherwise;
	private @Nullable EffectGlyph line;

	private final UnbakedGlyph.Stitcher target = new UnbakedGlyph.Stitcher() {
		@Override
		public BakedGlyph stitch(GlyphInfo info, GlyphBitmap bitmap) {
			return Objects.requireNonNullElse(Face.this.sheets.stitch(info, bitmap), Face.this.nothing);
		}

		@Override
		public BakedGlyph getMissing() {
			return Face.this.nothing;
		}
	};

	/**
	 * @param pixels    the size of the font on the screen
	 * @param unit      how many real pixels one unit of the font has
	 * @param lower     how many real pixels the letters are below the line that the game puts them on
	 * @param otherwise where to find letters that the file doesn't have
	 */
	Face(TextureManager textures, String name, byte[] file, int pixels, int unit, int lower, @Nullable GlyphSource otherwise) {
		this.letters = open(file, pixels, unit, lower);
		this.known = this.letters.getSupportedGlyphs();
		this.sheets = new GlyphStitcher(textures, PotentClient.id("font/" + name + "/" + number++));
		this.nothing = new EmptyGlyph(pixels / 2f / unit).bake(this.target);
		this.otherwise = otherwise;
	}

	/** The same steps as in the game's TrueTypeGlyphProviderDefinition, which only reads from resource packs. */
	private static TrueTypeGlyphProvider open(byte[] file, int pixels, int unit, int lower) {
		// FreeType reads from this memory as long as the font is open. Closing the font frees it.
		ByteBuffer memory = MemoryUtil.memAlloc(file.length).put(file).flip();
		synchronized (FreeTypeUtil.LIBRARY_LOCK) {
			FT_Face face;
			try (MemoryStack stack = MemoryStack.stackPush()) {
				PointerBuffer pointer = stack.mallocPointer(1);
				FreeTypeUtil.assertError(FreeType.FT_New_Memory_Face(FreeTypeUtil.getLibrary(), memory, 0, pointer), "Opening a font");
				face = FT_Face.create(pointer.get());
			}
			FreeTypeUtil.assertError(FreeType.FT_Select_Charmap(face, FreeType.FT_ENCODING_UNICODE), "Finding the letters");
			return new TrueTypeGlyphProvider(memory, face, (float) pixels / unit, unit, 0, (float) lower / unit, "");
		}
	}

	Font font() {
		return this.font;
	}

	boolean knows(int codepoint) {
		return this.known.contains(like(codepoint));
	}

	/** Some signs that the file doesn't have look like another one. German texts write their hyphens with the first of them. */
	private static int like(int codepoint) {
		return switch (codepoint) {
			case 0x2010, 0x2011 -> '-';
			case 0x02BB -> 0x2018;
			case 0x2009, 0x202F -> ' ';
			default -> codepoint;
		};
	}

	@Override
	public BakedGlyph getGlyph(int codepoint) {
		if (this.otherwise != null && !this.knows(codepoint)) {
			return this.otherwise.getGlyph(codepoint);
		}
		int wanted = like(codepoint);
		BakedGlyph glyph = this.drawn.get(wanted);
		if (glyph == null) {
			UnbakedGlyph letter = this.letters.getGlyph(wanted);
			glyph = letter == null ? this.nothing : letter.bake(this.target);
			this.drawn.put(wanted, glyph);
		}
		return glyph;
	}

	/** For text that is scrambled on purpose. Any letters will do. */
	@Override
	public BakedGlyph getRandomGlyph(RandomSource random, int width) {
		return this.getGlyph('A' + random.nextInt(26));
	}

	@Override
	public GlyphSource glyphs(FontDescription font) {
		return this;
	}

	/** Lines under and through text. */
	@Override
	public EffectGlyph effect() {
		if (this.line == null) {
			this.line = Objects.requireNonNull(SpecialGlyphs.WHITE.bake(this.sheets));
		}
		return this.line;
	}

	@Override
	public void close() {
		this.sheets.close();
		this.letters.close();
	}
}
