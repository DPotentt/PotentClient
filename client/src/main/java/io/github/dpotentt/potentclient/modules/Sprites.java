package io.github.dpotentt.potentclient.modules;

import io.github.dpotentt.potentclient.ui.draw.Canvas;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import org.jspecify.annotations.Nullable;

/** Other colours for what the game draws on the screen. Called for everything it draws there, but only while a module wants something (see SpritesMixin). */
public final class Sprites {
	/** Around the box next to the mouse, its pictures are empty for so far. */
	private static final int MARGIN = 9;

	private Sprites() {
	}

	/** What gets a new colour instead of a tint. */
	private static @Nullable Look painted(String path) {
		if (!path.startsWith("hud/")) {
			return null;
		}
		if (path.startsWith("hud/heart/")) {
			if (path.startsWith("absorbing", 10)) {
				return Looks.ABSORPTION;
			}
			// Poison, withering and cold have hearts of their own, and the player has to see that.
			return path.startsWith("full", 10) || path.startsWith("half", 10) || path.startsWith("hardcore_full", 10) || path.startsWith("hardcore_half", 10)
					? Looks.HEARTS : null;
		}
		return switch (path) {
			case "hud/food_full", "hud/food_half" -> Looks.FOOD;
			case "hud/armor_full", "hud/armor_half" -> Looks.ARMOR;
			case "hud/air", "hud/air_bursting" -> Looks.AIR;
			case "hud/experience_bar_progress" -> Looks.XP_BAR;
			case "hud/crosshair" -> Looks.CROSSHAIR;
			default -> null;
		};
	}

	/** What keeps its own colours below the new one. */
	private static @Nullable Look tinted(String path) {
		if (path.startsWith("hud/heart/container")) {
			return Looks.HEART_BACKGROUND;
		}
		if (path.startsWith("hud/hotbar")) {
			return path.equals("hud/hotbar_selection") ? Looks.HOTBAR_SELECTION : Looks.HOTBAR;
		}
		if (path.startsWith("widget/button") || path.startsWith("widget/slider")) {
			return Looks.BUTTONS;
		}
		if (path.startsWith("boss_bar/")) {
			return Looks.BOSS_BAR;
		}
		if (path.startsWith("toast/")) {
			return Looks.TOASTS;
		}
		return path.startsWith("container/") ? Looks.INVENTORY : null;
	}

	public static int tint(Identifier sprite, int color) {
		Look look = tinted(sprite.getPath());
		return look != null && look.on() ? ARGB.multiply(color, look.color()) : color;
	}

	/** @param texture a whole picture, such as the window of a chest */
	public static int tintTexture(Identifier texture, int color) {
		return Looks.INVENTORY.on() && texture.getPath().startsWith("textures/gui/container/") ? ARGB.multiply(color, Looks.INVENTORY.color()) : color;
	}

	/** @return whether it has been drawn, and the game doesn't have to */
	public static boolean draw(GuiGraphicsExtractor graphics, Identifier sprite, int x, int y, int width, int height, int color) {
		String path = sprite.getPath();
		if (path.startsWith("tooltip/")) {
			return tooltip(graphics, path, x, y, width, height);
		}
		return drawPart(graphics, sprite, width, height, 0, 0, x, y, width, height, color);
	}

	/** The same for a part of a picture, as in bars. */
	public static boolean drawPart(GuiGraphicsExtractor graphics, Identifier sprite, int wholeWidth, int wholeHeight, int fromX, int fromY, int x, int y,
			int width, int height, int color) {
		Look look = painted(sprite.getPath());
		if (look == null || !look.on()) {
			return false;
		}
		graphics.blit(GuiPipeline.TEXTURED, Repainted.grey(sprite), x, y, fromX, fromY, width, height, wholeWidth, wholeHeight, ARGB.multiply(color, look.color()));
		return true;
	}

	private static boolean tooltip(GuiGraphicsExtractor graphics, String path, int x, int y, int width, int height) {
		boolean frame = path.endsWith("frame");
		Look look = frame ? Looks.TOOLTIP_LINE : Looks.TOOLTIP;
		if (!look.on()) {
			return false;
		}
		int left = x + MARGIN;
		int top = y + MARGIN;
		int right = x + width - MARGIN;
		int bottom = y + height - MARGIN;
		Canvas canvas = Canvas.of(graphics);
		if (frame) {
			canvas.fill(left, top, right - left, 1, look.color());
			canvas.fill(left, bottom - 1, right - left, 1, look.color());
			canvas.fill(left, top + 1, 1, bottom - top - 2, look.color());
			canvas.fill(right - 1, top + 1, 1, bottom - top - 2, look.color());
		} else {
			// Its corners are missing, as in the game's own.
			canvas.fill(left - 1, top, right - left + 2, bottom - top, look.color());
			canvas.fill(left, top - 1, right - left, 1, look.color());
			canvas.fill(left, bottom, right - left, 1, look.color());
		}
		return true;
	}

	/** The game writes some things always in the same colour, and only by that they can be told apart. */
	public static int text(int color) {
		return switch (color) {
			case 0xFF80FF20 -> Looks.XP_NUMBER.or(color);
			case 0xFF404040 -> Looks.INVENTORY_TITLE.or(color);
			default -> color;
		};
	}
}
