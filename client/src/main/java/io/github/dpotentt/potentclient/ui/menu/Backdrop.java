package io.github.dpotentt.potentclient.ui.menu;

import io.github.dpotentt.potentclient.PotentClient;
import io.github.dpotentt.potentclient.settings.ClientSettings;
import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Honeycomb;
import io.github.dpotentt.potentclient.ui.draw.Paint;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** What is behind the menus outside of a world: a video or the game's landscape, darkened. Without the video, the honeycomb is over it. */
public final class Backdrop {
	private final Honeycomb honeycomb = new Honeycomb();

	private enum View {
		VIDEO, LANDSCAPE, NOTHING
	}

	/** Draws what is behind everything. @return what it was */
	private static View drawView(GuiGraphicsExtractor graphics, int width, int height) {
		ClientSettings.Behind behind = PotentClient.settings().behindMenus;
		if (behind == ClientSettings.Behind.PLAIN) {
			Canvas.of(graphics).fill(0, 0, width, height, Palette.NIGHT);
			return View.NOTHING;
		}
		// The file may have something that only another release knows, and the video may be missing.
		if (behind != ClientSettings.Behind.LANDSCAPE && Wallpaper.draw(graphics, width, height)) {
			return View.VIDEO;
		}
		Minecraft.getInstance().gameRenderer.panorama().extractRenderState(graphics, width, height);
		graphics.nextStratum();
		return View.LANDSCAPE;
	}

	/** For the game's own screens, instead of its landscape. @return whether there is something else to be seen */
	public static boolean replaces(GuiGraphicsExtractor graphics) {
		return PotentClient.settings().behindMenus == ClientSettings.Behind.VIDEO && Wallpaper.draw(graphics, graphics.guiWidth(), graphics.guiHeight());
	}

	/**
	 * @param dark      from 0 to 1, how much of the view is hidden
	 * @param honeycomb how visible that is; less behind a lot of text
	 */
	public void draw(GuiGraphicsExtractor graphics, float dark, float honeycomb) {
		int width = graphics.guiWidth();
		int height = graphics.guiHeight();
		Canvas canvas = Canvas.of(graphics);
		View view = drawView(graphics, width, height);
		if (view != View.NOTHING) {
			shade(canvas, width, height, dark);
		}
		// The video has enough to look at.
		if (view != View.VIDEO) {
			this.draw(canvas, width, height, honeycomb);
		}
	}

	/** For the main menu: the view is easy to see, and only gets darker towards the edges with the small texts. */
	public void drawBright(GuiGraphicsExtractor graphics) {
		int width = graphics.guiWidth();
		int height = graphics.guiHeight();
		Canvas canvas = Canvas.of(graphics);
		View view = drawView(graphics, width, height);
		if (view != View.NOTHING) {
			float middle = canvas.snap(height * 0.4f);
			canvas.fill(0, 0, width, middle,
					Paint.topToBottom(Palette.fade(0xFF08050F, 0.5f), Palette.fade(0xFF08050F, 0.28f)));
			canvas.fill(0, middle, width, height - middle,
					Paint.topToBottom(Palette.fade(0xFF08050F, 0.28f), Palette.fade(0xFF08050F, 0.68f)));
		}
		if (view != View.VIDEO) {
			this.draw(canvas, width, height, 1);
		}
	}

	/** Darker towards the left, where the text is. Two layers would be easier, but each one costs the graphics card time. */
	private static void shade(Canvas canvas, int width, int height, float dark) {
		float middle = canvas.snap(width * 0.7f);
		canvas.fill(0, 0, middle, height,
				Paint.leftToRight(Palette.fade(Palette.NIGHT, 1 - (1 - dark) * 0.1f), Palette.fade(0xFF08050F, dark)));
		canvas.fill(middle, 0, width - middle, height, Palette.fade(0xFF08050F, dark));
	}

	private void draw(Canvas canvas, int width, int height, float honeycomb) {
		GuiGraphicsExtractor graphics = canvas.graphics();
		boolean mouse = Minecraft.getInstance().getLastInputType().isMouse();
		float before = canvas.fade(honeycomb);
		this.honeycomb.draw(canvas, width, height, width * 0.3f, width * 0.85f,
				mouse ? graphics.mouseX() : -1, mouse ? graphics.mouseY() : -1);
		canvas.opacity(before);
	}
}
