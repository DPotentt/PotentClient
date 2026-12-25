package io.github.dpotentt.potentclient.ui.widget;

import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.draw.Type;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/** The name of the lines that follow. */
public final class Heading extends Row {
	public Heading(Component name) {
		super(name, 21);
		this.active = false;
	}

	@Override
	protected void draw(Canvas canvas, float lit) {
		canvas.text(Type.STRONG, canvas.fit(Type.STRONG, this.getMessage(), this.getWidth() - 4), this.getX() + 2,
				this.getBottom() - 8, Palette.PURPLE_LIGHT);
	}

	@Override
	protected float drawValue(Canvas canvas, float right, float middle, float lit) {
		return right;
	}

	@Override
	protected void handleCursor(GuiGraphicsExtractor graphics) {
	}

	@Override
	public int matches(String[] words) {
		return 0;
	}

	@Override
	public boolean standsAlone() {
		return true;
	}
}
