package io.github.dpotentt.potentclient.ui.widget;

import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import net.minecraft.network.chat.Component;

/** Something in a list that isn't as wide as the list. As many as there is room for are next to each other. */
public abstract class Card extends Row {
	/** From one card to the next. */
	static final int GAP = 6;
	private static final int TALL = 28;
	/** Cards get wider than that, but not narrower as long as there is another way. */
	private static final int NARROWEST = 122;
	private static final int MOST = 3;

	protected Card(Component name) {
		super(name, TALL);
	}

	/** @return how many cards are next to each other in a list of this width */
	static int columns(int width) {
		return Math.clamp((width + GAP) / (NARROWEST + GAP), 1, MOST);
	}

	/** @param on from 0 to 1, whether what it stands for is switched on */
	protected final void drawFrame(Canvas canvas, float lit, float on) {
		canvas.card(this.getX(), this.getY(), this.getWidth(), this.getHeight(), 6, Palette.mix(0x8C15121D, 0xCC262131, lit),
				Palette.mix(Palette.mix(0x24FFFFFF, Palette.PURPLE, on), Palette.PURPLE_LIGHT, lit * 0.6f));
	}

	/** Cards draw everything themselves. */
	@Override
	protected abstract void draw(Canvas canvas, float lit);

	@Override
	protected final float drawValue(Canvas canvas, float right, float middle, float lit) {
		return right;
	}

	@Override
	public boolean standsAlone() {
		return true;
	}
}
