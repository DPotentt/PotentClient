package io.github.dpotentt.potentclient.ui.draw;

import com.mojang.blaze3d.platform.NativeImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import org.slf4j.LoggerFactory;

/**
 * The outline of one of the game's own small pictures, to draw it again in any colour. It comes from the resource pack
 * that is in use, so it fits whatever the picture looks like there.
 *
 * @param size of the picture in its own pixels
 * @param rows the pixels, in pieces of one line each
 */
public record Stencil(int size, List<Row> rows) {
	record Row(int left, int right, int y) {
	}

	private static final Map<Identifier, Stencil> READ = new HashMap<>();
	/** Counts how often the game has loaded its resources. */
	private static volatile int loaded;
	private static int readFor;

	/** The game loads its resources, maybe from other packs than before. */
	public static void forget() {
		loaded++;
	}

	/** @param sprite what the game calls it, such as {@code hud/food_empty} */
	public static Stencil of(Identifier sprite) {
		int now = loaded;
		if (readFor != now) {
			readFor = now;
			READ.clear();
		}
		return READ.computeIfAbsent(sprite, Stencil::read);
	}

	private static Stencil read(Identifier sprite) {
		Identifier file = sprite.withPath(path -> "textures/gui/sprites/" + path + ".png");
		try (InputStream from = Minecraft.getInstance().getResourceManager().open(file); NativeImage image = NativeImage.read(from)) {
			int size = image.getWidth();
			List<Row> rows = new ArrayList<>();
			for (int y = 0; y < Math.min(size, image.getHeight()); y++) {
				int start = -1;
				for (int x = 0; x <= size; x++) {
					boolean edge = isEdge(image, x, y);
					if (edge && start < 0) {
						start = x;
					} else if (!edge && start >= 0) {
						rows.add(new Row(start, x, y));
						start = -1;
					}
				}
			}
			return new Stencil(size, rows);
		} catch (IOException | RuntimeException e) {
			LoggerFactory.getLogger("Potent Client").warn("The picture {} can't be read", file, e);
			return new Stencil(1, List.of());
		}
	}

	private static boolean isVisible(NativeImage image, int x, int y) {
		return x >= 0 && y >= 0 && x < image.getWidth() && y < image.getHeight() && image.getPixel(x, y) >>> 24 > 100;
	}

	private static boolean isEdge(NativeImage image, int x, int y) {
		return isVisible(image, x, y) && !(isVisible(image, x - 1, y) && isVisible(image, x + 1, y) && isVisible(image, x, y - 1) && isVisible(image, x, y + 1));
	}
}
