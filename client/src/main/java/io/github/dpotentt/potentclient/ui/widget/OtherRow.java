package io.github.dpotentt.potentclient.ui.widget;

import io.github.dpotentt.potentclient.ui.draw.Canvas;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** A widget of another mod that we know nothing about. It looks and works as it does on the game's own page. */
final class OtherRow extends GameRow<AbstractWidget> {
	OtherRow(AbstractWidget widget) {
		super(widget.getMessage(), widget, false);
		this.setHeight(widget.getHeight() + 4);
	}

	@Override
	protected void draw(Canvas canvas, float lit) {
		this.widget.setWidth(Math.min(this.widget.getWidth(), this.getWidth() - 2 * PADDING));
		this.widget.setPosition(this.getX() + (this.getWidth() - this.widget.getWidth()) / 2, this.getY() + 2);
		this.widget.extractRenderState(canvas.graphics());
	}

	@Override
	protected float drawValue(Canvas canvas, float right, float middle, float lit) {
		return right;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		return this.widget.mouseClicked(event, doubleClick);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		return this.widget.mouseReleased(event);
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		return this.widget.mouseDragged(event, dx, dy);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		return this.widget.keyPressed(event);
	}

	@Override
	public boolean charTyped(CharacterEvent event) {
		return this.widget.charTyped(event);
	}

	@Override
	public void setFocused(boolean focused) {
		super.setFocused(focused);
		this.widget.setFocused(focused);
	}

	@Override
	public Component getMessage() {
		return this.widget.getMessage();
	}
}
