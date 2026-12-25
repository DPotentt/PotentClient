package io.github.dpotentt.potentclient.ui.widget;

import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Motion;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.draw.Type;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Util;
import org.jspecify.annotations.Nullable;

/** The small card with an explanation that appears when the mouse rests on something. */
public final class Hint {
	private static final int WAIT = 350;
	private static final int WIDEST = 180;
	private static final int PADDING = 6;
	private static final int GAP = 4;

	private static @Nullable AbstractWidget owner;
	private static long since;
	private static long lastOffer;
	private static Motion shown = new Motion(0, 0.05f);

	private Hint() {
	}

	/** Call this in every frame as long as the hint should be there. */
	public static void offer(GuiGraphicsExtractor graphics, AbstractWidget widget, Component text) {
		long now = Util.getMillis();
		if (owner != widget || now - lastOffer > 100) {
			owner = widget;
			since = now;
			shown = new Motion(0, 0.05f);
		}
		lastOffer = now;
		if (now - since >= WAIT || Motion.isStill()) {
			graphics.deferredTooltip = () -> draw(graphics, widget, text);
		}
	}

	private static void draw(GuiGraphicsExtractor graphics, AbstractWidget widget, Component text) {
		Canvas canvas = Canvas.of(graphics);
		int widest = Math.min(WIDEST, graphics.guiWidth() - 2 * (PADDING + GAP));
		List<FormattedCharSequence> lines = canvas.wrap(Type.SMALL, text, widest);
		float lineHeight = canvas.lineHeight(Type.SMALL);
		float width = 0;
		for (FormattedCharSequence line : lines) {
			width = Math.max(width, canvas.width(Type.SMALL, line));
		}
		width += 2 * PADDING;
		float height = lines.size() * lineHeight + 2 * PADDING - 2;

		// Under the mouse, or under the widget if the keyboard is used. Above it if there is no room below.
		boolean mouse = Minecraft.getInstance().getLastInputType().isMouse();
		float x = mouse ? graphics.mouseX() - 6 : widget.getX() + PADDING;
		float y = widget.getBottom() + GAP;
		if (y + height > graphics.guiHeight() - GAP) {
			y = widget.getY() - GAP - height;
		}
		x = Math.clamp(x, GAP, Math.max(GAP, graphics.guiWidth() - GAP - width));
		y = Math.max(GAP, y);

		float before = canvas.fade(shown.to(canvas, 1));
		canvas.glow(x, y + 2, width, height, 5, 10, 0xB0000000);
		canvas.card(x, y, width, height, 5, 0xFF1B1724, Palette.LINE_LIT);
		float middle = y + PADDING - 1 + lineHeight / 2;
		for (FormattedCharSequence line : lines) {
			canvas.text(Type.SMALL, line, x + PADDING, middle, Palette.TEXT);
			middle += lineHeight;
		}
		canvas.opacity(before);
	}
}
