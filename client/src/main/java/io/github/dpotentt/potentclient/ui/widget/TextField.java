package io.github.dpotentt.potentclient.ui.widget;

import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.draw.Motion;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.draw.Type;
import java.util.function.Consumer;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;

/**
 * The game's own text field, which knows everything about typing, in our own frame and letters. The letters are only there for
 * one GUI scale, and drawing them after that can stop the graphics card. So a screen needs a new field in every init.
 */
public final class TextField extends EditBox {
	public static final int HEIGHT = 18;
	private static final int ICON = 13;

	private final Icon icon;
	private final Motion light = new Motion(0, 0.06f);

	/**
	 * @param name    also what is in it as long as nothing is typed
	 * @param longest how many letters there can be
	 * @param changed is called with the text whenever it changes
	 */
	public TextField(Component name, Icon icon, int longest, Consumer<String> changed) {
		super(Canvas.typingFont(Type.BODY), 0, HEIGHT, name);
		this.icon = icon;
		this.setHint(name.copy().withColor(Palette.FAINT));
		this.setTextColor(Palette.TEXT);
		this.setTextShadow(false);
		this.setInvertHighlightedTextColor(false);
		this.setMaxLength(longest);
		this.setResponder(changed);
	}

	/** @param width of all of it, with the icon */
	public void place(int x, int y, int width) {
		this.setRectangle(width - ICON, HEIGHT, x + ICON, y);
	}

	@Override
	protected boolean areCoordinatesInRectangle(double x, double y) {
		return super.areCoordinatesInRectangle(x < this.getX() ? x + ICON : x, y);
	}

	/** The game would draw its own frame. */
	@Override
	public boolean isBordered() {
		return false;
	}

	@Override
	public int getInnerWidth() {
		return this.getWidth() - 10;
	}

	@Override
	public void extractWidgetRenderState(GuiGraphicsExtractor graphics) {
		Canvas canvas = Canvas.of(graphics);
		float lit = this.light.to(canvas, this.isFocused() ? 1 : this.isHovered() ? 0.35f : 0);
		float x = this.getX() - ICON;
		canvas.card(x, this.getY(), this.getWidth() + ICON, HEIGHT, 5, 0x99120F1A, Palette.mix(Palette.LINE_LIT, Palette.PURPLE, lit));
		canvas.icon(this.icon, x + 10, this.getY() + HEIGHT / 2f, 9, Palette.mix(Palette.MUTED, Palette.PURPLE_LIGHT, lit));
		super.extractWidgetRenderState(graphics);
	}
}
