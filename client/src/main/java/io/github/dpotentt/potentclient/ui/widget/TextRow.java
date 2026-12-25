package io.github.dpotentt.potentclient.ui.widget;

import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Paint;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.draw.Type;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/** Some sentences, on as many lines as they need. */
public final class TextRow extends Row {
	private static final int SPACE = 5;
	private static final int MARK_ROOM = 12;

	private final int mark;
	private List<FormattedCharSequence> lines = List.of();
	private int fittedTo;
	private float lineHeight;

	/** @param mark the colour of a small hexagon in front of it, or 0 */
	public TextRow(Component text, int mark) {
		super(text);
		this.mark = mark;
	}

	private int indent() {
		return this.mark == 0 ? 0 : MARK_ROOM;
	}

	@Override
	protected void fitTo(Canvas canvas, int width) {
		// The letters change with the GUI scale, and the height of a line with them.
		float height = canvas.lineHeight(Type.BODY);
		if (this.fittedTo != width || this.lineHeight != height) {
			this.fittedTo = width;
			this.lineHeight = height;
			this.lines = canvas.wrap(Type.BODY, this.getMessage(), width - 2 * PADDING - this.indent());
			this.setHeight((int) Math.ceil(this.lines.size() * height) + 2 * SPACE);
		}
	}

	@Override
	protected void draw(Canvas canvas, float lit) {
		float x = this.getX() + PADDING;
		float middle = this.getY() + SPACE + this.lineHeight / 2;
		if (this.mark != 0) {
			canvas.hexagon(x + 3, middle, 7, Paint.of(this.mark), Paint.of(0));
		}
		for (FormattedCharSequence line : this.lines) {
			canvas.text(Type.BODY, line, x + this.indent(), middle, Palette.MUTED);
			middle += this.lineHeight;
		}
	}

	@Override
	protected float drawValue(Canvas canvas, float right, float middle, float lit) {
		return right;
	}

	@Override
	public int matches(String[] words) {
		return 0;
	}

	@Override
	protected void handleCursor(GuiGraphicsExtractor graphics) {
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		return false;
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		return false;
	}

	@Override
	protected void updateWidgetNarration(NarrationElementOutput output) {
		output.add(NarratedElementType.TITLE, this.getMessage());
	}
}
