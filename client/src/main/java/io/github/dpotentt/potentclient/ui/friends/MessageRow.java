package io.github.dpotentt.potentclient.ui.friends;

import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.draw.Type;
import io.github.dpotentt.potentclient.ui.widget.Row;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.jspecify.annotations.Nullable;

/** A message in a chat: the player's own on the right, the friend's on the left. Or only a line in the middle, such as a date. */
final class MessageRow extends Row {
	private static final int SIDE = 6;
	private static final int ABOVE = 4;
	private static final int TIME = 10;

	enum Side {
		LEFT, RIGHT, MIDDLE
	}

	private final Side side;
	private final @Nullable Component time;
	/** Free space above it. */
	private final int gap;
	private List<FormattedCharSequence> lines = List.of();
	private int fittedTo;
	private float lineHeight;
	private float textWidth;

	/**
	 * @param follows whether the one before is by the same person and hardly older
	 * @param time    shown below it, or nothing if the next one belongs to it
	 */
	MessageRow(Component text, Side side, boolean follows, @Nullable Component time) {
		super(text);
		this.side = side;
		this.gap = follows ? 1 : 6;
		this.time = time;
	}

	@Override
	public boolean standsAlone() {
		return true;
	}

	private Type type() {
		return this.side == Side.MIDDLE ? Type.SMALL : Type.BODY;
	}

	@Override
	protected void fitTo(Canvas canvas, int width) {
		float height = canvas.lineHeight(this.type());
		if (this.fittedTo == width && this.lineHeight == height) {
			return;
		}
		this.fittedTo = width;
		this.lineHeight = height;
		this.lines = canvas.wrap(this.type(), this.getMessage(), (this.side == Side.MIDDLE ? width : width * 0.78f) - 2 * SIDE);
		this.textWidth = 0;
		for (FormattedCharSequence line : this.lines) {
			this.textWidth = Math.max(this.textWidth, canvas.width(this.type(), line));
		}
		this.setHeight((int) Math.ceil(this.gap + this.lines.size() * height + 2 * ABOVE) + (this.time == null ? 0 : TIME));
	}

	@Override
	protected void draw(Canvas canvas, float lit) {
		float width = this.textWidth + 2 * SIDE;
		float height = this.lines.size() * this.lineHeight + 2 * ABOVE;
		float x = switch (this.side) {
			case LEFT -> this.getX();
			case RIGHT -> this.getRight() - width;
			case MIDDLE -> this.getX() + (this.getWidth() - width) / 2;
		};
		float y = this.getY() + this.gap;
		if (this.side != Side.MIDDLE) {
			canvas.box(x, y, width, height, 6, this.side == Side.RIGHT ? 0xFF6D28D9 : Palette.SURFACE_LIT);
		}
		float middle = y + ABOVE + this.lineHeight / 2;
		for (FormattedCharSequence line : this.lines) {
			if (this.side == Side.MIDDLE) {
				canvas.textCentered(Type.SMALL, line, x + width / 2, middle, Palette.FAINT);
			} else {
				canvas.text(Type.BODY, line, x + SIDE, middle, Palette.TEXT);
			}
			middle += this.lineHeight;
		}
		if (this.time != null) {
			float below = y + height + TIME / 2f + 1;
			if (this.side == Side.RIGHT) {
				canvas.textRight(Type.SMALL, this.time, this.getRight() - 2, below, Palette.FAINT);
			} else {
				canvas.text(Type.SMALL, this.time, x + 2, below, Palette.FAINT);
			}
		}
	}

	@Override
	protected float drawValue(Canvas canvas, float right, float middle, float lit) {
		return right;
	}

	@Override
	protected void handleCursor(GuiGraphicsExtractor graphics) {
	}

	/** There is nothing to press. */
	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		return false;
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		return false;
	}
}
