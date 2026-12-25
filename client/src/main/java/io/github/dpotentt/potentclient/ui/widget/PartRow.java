package io.github.dpotentt.potentclient.ui.widget;

import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.draw.Paint;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.draw.Type;
import java.util.function.BooleanSupplier;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/** One of many things that can be switched on and off right here, and that open if the rest of the row is pressed. */
public final class PartRow extends Row {
	/** Draws what it looks like. */
	public interface Picture {
		void draw(Canvas canvas, float centerX, float centerY, float opacity);
	}

	private static final float PICTURE = 18;
	private static final float ARROW = 14;

	private final Picture picture;
	private final BooleanSupplier state;
	private final BooleanSupplier changed;
	private final Runnable toggle;
	private final Runnable open;
	private final Pill pill;

	/** @param changed whether to mark it, because something inside isn't as it was at first */
	public PartRow(Component name, Picture picture, BooleanSupplier state, BooleanSupplier changed, Runnable toggle, Runnable open) {
		super(name);
		this.picture = picture;
		this.state = state;
		this.changed = changed;
		this.toggle = toggle;
		this.open = open;
		this.pill = new Pill(state.getAsBoolean());
	}

	@Override
	protected void press(InputWithModifiers input) {
		this.open.run();
	}

	@Override
	public void onClick(MouseButtonEvent event, boolean doubleClick) {
		float left = this.getRight() - PADDING - ARROW - Pill.WIDTH;
		if (event.x() >= left - 5 && event.x() < left + Pill.WIDTH + 4) {
			this.toggle.run();
		} else {
			this.press(event);
		}
	}

	@Override
	protected void draw(Canvas canvas, float lit) {
		float middle = this.getY() + this.getHeight() / 2f;
		this.drawLight(canvas, lit);
		boolean on = this.state.getAsBoolean();
		float left = this.getX() + PADDING;
		this.picture.draw(canvas, left + 6, middle, on ? 1 : 0.35f);
		float end = this.drawValue(canvas, this.getRight() - PADDING, middle, lit);
		this.drawName(canvas, Type.BODY, left + PICTURE, end - 6, middle, on ? Palette.mix(0xFFD9D5E4, Palette.WHITE, lit) : Palette.MUTED);
	}

	@Override
	protected float drawValue(Canvas canvas, float right, float middle, float lit) {
		canvas.icon(Icon.RIGHT, right - 4 + lit, middle, 10, Palette.mix(Palette.FAINT, Palette.PURPLE_LIGHT, lit));
		float left = right - ARROW - Pill.WIDTH;
		this.pill.draw(canvas, left, middle, this.state.getAsBoolean(), lit, 1);
		if (this.changed.getAsBoolean()) {
			canvas.hexagon(left - 8, middle, 6, Paint.of(Palette.PURPLE_LIGHT), Paint.of(0));
			left -= 12;
		}
		return left;
	}

	@Override
	protected void updateWidgetNarration(NarrationElementOutput output) {
		output.add(NarratedElementType.TITLE, CommonComponents.optionNameValue(this.getMessage(),
				this.state.getAsBoolean() ? CommonComponents.OPTION_ON : CommonComponents.OPTION_OFF));
		output.add(NarratedElementType.USAGE, Component.translatable("narration.button.usage.focused"));
	}
}
