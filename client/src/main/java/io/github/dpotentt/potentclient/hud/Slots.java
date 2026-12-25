package io.github.dpotentt.potentclient.hud;

import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.resources.Identifier;

/** Slots that look like those of the game: cut out of its own pictures, so that they also follow resource packs. */
public final class Slots {
	/** From one slot to the next. */
	public static final int STEP = 20;
	/** From the corner of all slots to the first thing. */
	public static final int EDGE = 3;
	/** The same in a chest, whose slots are closer together. */
	public static final int CHEST_STEP = 18;
	public static final int CHEST_EDGE = 5;

	private static final Identifier HOTBAR = Identifier.withDefaultNamespace("hud/hotbar");
	private static final Identifier CHEST = Identifier.withDefaultNamespace("container/slot");
	private static final int LONGEST = 9;
	private static final int HOTBAR_WIDTH = LONGEST * STEP + 2;
	private static final int HOTBAR_HEIGHT = STEP + 2;

	private Slots() {
	}

	/** @return how long this many slots of the hotbar are, with their edges */
	public static int length(int slots) {
		return slots * STEP + 2;
	}

	public static int chestLength(int slots) {
		return slots * CHEST_STEP + 2 * CHEST_EDGE - 2;
	}

	/** Draws rows of the hotbar. Between two of them there is one line, as between two slots. @param tint white leaves them as they are */
	public static void draw(Canvas canvas, float x, float y, int columns, int rows, int tint) {
		canvas.move(x, y);
		int right = columns * STEP + 1;
		int bottom = rows * STEP + 1;
		row(canvas, columns, right, 0, 0, 1, tint);
		for (int i = 0; i < rows; i++) {
			row(canvas, columns, right, 1, 1 + i * STEP, STEP, tint);
		}
		row(canvas, columns, right, HOTBAR_HEIGHT - 1, bottom, 1, tint);
		canvas.moveBack();
	}

	private static void row(Canvas canvas, int columns, int right, int from, int y, int height, int tint) {
		part(canvas, 0, from, 0, y, 1, height, tint);
		for (int done = 0; done < columns; done += LONGEST) {
			part(canvas, 1, from, 1 + done * STEP, y, Math.min(LONGEST, columns - done) * STEP, height, tint);
		}
		part(canvas, HOTBAR_WIDTH - 1, from, right, y, 1, height, tint);
	}

	private static void part(Canvas canvas, int fromX, int fromY, int x, int y, int width, int height, int tint) {
		canvas.graphics().blitSprite(GuiPipeline.TEXTURED, HOTBAR, HOTBAR_WIDTH, HOTBAR_HEIGHT, fromX, fromY, x, y, width, height,
				Palette.fade(tint, canvas.opacity()));
	}

	/** Draws slots as in the window of a chest. @param width and height of the window, which may have more in it than slots */
	public static void drawChest(Canvas canvas, int columns, int rows, int width, int height, int tint) {
		canvas.raised(0, 0, width, height, Palette.times(0xFFC6C6C6, tint), 0xFF000000, Palette.times(0xFFFFFFFF, tint), Palette.times(0xFF555555, tint));
		for (int i = 0; i < columns * rows; i++) {
			canvas.graphics().blitSprite(GuiPipeline.TEXTURED, CHEST, CHEST_EDGE - 1 + i % columns * CHEST_STEP, CHEST_EDGE - 1 + i / columns * CHEST_STEP,
					CHEST_STEP, CHEST_STEP, Palette.fade(tint, canvas.opacity()));
		}
	}

	/** The bar for durability as the game has it, inside of a slot. @param x and y of the thing */
	public static void bar(Canvas canvas, float x, float y, float part, int color) {
		canvas.fill(x + 2, y + 13, 13, 2, 0xFF000000);
		canvas.fill(x + 2, y + 13, Math.round(13 * part), 1, color);
	}
}
