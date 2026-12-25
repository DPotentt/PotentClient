package io.github.dpotentt.potentclient.ui.menu;

import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Entrance;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.draw.Type;
import io.github.dpotentt.potentclient.ui.widget.HexButton;
import java.util.function.Consumer;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** The middle of the main menu: the logo, wide buttons below it, and the icons at the bottom of the window. */
final class MiddleButtons extends MenuButtons<WideButton> {
	private static final int LOGO = 52;
	private static final int SMALLEST_LOGO = 26;
	/** From the logo to the first button. */
	private static final int GAP = 16;
	private static final int STEP = 28;
	private static final int SMALLEST_STEP = 15;

	private int center;
	private int bottom;
	private int textHeight;
	private int textsLeft;
	private int textsRight;
	private int width;
	private int logo;
	private int logoTop;

	MiddleButtons(Screen screen, Consumer<AbstractWidget> add, Entrance entrance) {
		super(screen, add, entrance);
	}

	void line(String key, Icon icon) {
		this.line(this.take(key), icon, false);
	}

	/**
	 * The row of icons is between the texts at the bottom of the screen if it fits, and above them otherwise.
	 *
	 * @param center     of everything, from left to right
	 * @param bottom     where the row of icons ends if it is between the texts
	 * @param textHeight how much higher it is otherwise
	 * @param textsLeft  where the text on the left ends
	 * @param textsRight where the text on the right begins
	 */
	void place(int center, int bottom, int textHeight, int textsLeft, int textsRight) {
		this.center = center;
		this.bottom = bottom;
		this.textHeight = textHeight;
		this.textsLeft = textsLeft;
		this.textsRight = textsRight;
		this.arrange();
	}

	@Override
	protected void arrange() {
		int count = Math.max(1, this.lines.size());
		int top = 10;
		// Another mod can still add an icon when everything has its place.
		int iconsLeft = this.center - this.iconsWidth() / 2;
		boolean isBetween = this.textsLeft < iconsLeft && iconsLeft + this.iconsWidth() < this.textsRight;
		int iconsBottom = this.bottom - (isBetween ? 0 : this.textHeight);
		int room = iconsBottom - HexButton.SIZE - 6 - top;
		int step = Math.clamp((room - LOGO - GAP) / count, SMALLEST_STEP, STEP);
		this.logo = Math.clamp(room - GAP - count * step, SMALLEST_LOGO, LOGO);
		int height = this.logo + GAP + count * step;
		// A little above the middle looks as if it were in the middle.
		this.logoTop = top + Math.max(0, (room - height) * 2 / 5);

		int space = Math.max(2, step / 5);
		this.width = Math.clamp((int) (this.screen.width * 0.32f), 152, 200);
		for (Line<WideButton> line : this.lines) {
			this.width = Math.max(this.width, WideButton.widthOf(line.name));
		}
		this.width = Math.min(this.width, 2 * (this.screen.width - 8 - this.center));
		int y = this.logoTop + this.logo + GAP;
		for (Line<WideButton> line : this.lines) {
			if (line.shown == null) {
				line.shown = this.added(line.button != null
						? WideButton.of(line.icon, line.name, line.button)
						: WideButton.of(line.icon, line.name, line.action));
			}
			line.shown.place(this.left(), y, this.width, step - space);
			y += step;
		}
		this.placeIcons(iconsLeft, iconsBottom);
	}

	/** Where the buttons begin. */
	int left() {
		return this.center - this.width / 2;
	}

	void drawLogo(Canvas canvas) {
		canvas.logo(this.center, this.logoTop + this.logo / 2f, this.logo);
	}

	/** Between the logo and the buttons there is room for a few words, unless it is very narrow. */
	void drawBelowLogo(Canvas canvas, Component words) {
		if (this.logo > SMALLEST_LOGO) {
			float room = 2 * Math.min(this.center, this.screen.width - this.center) - 16;
			float width = Math.min(room, canvas.width(Type.SMALL, words));
			float middle = this.logoTop + this.logo + GAP / 2f - 1;
			// Behind it can be anything, from the night to the sun.
			canvas.glow(this.center - width / 2, middle - 1, width, 2, 1, 9, 0xA008050F);
			canvas.textCentered(Type.SMALL, canvas.fit(Type.SMALL, words, room), this.center, middle, Palette.PURPLE_LIGHT);
		}
	}
}
