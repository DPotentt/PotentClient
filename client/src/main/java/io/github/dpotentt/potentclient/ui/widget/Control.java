package io.github.dpotentt.potentclient.ui.widget;

import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Motion;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/** A part of the interface that the mouse and the keyboard can use. It lights up when it is about to be used. */
public abstract class Control extends AbstractWidget {
	private final Motion light = new Motion(0, 0.06f);
	private @Nullable Component hint;
	private float shift;

	/** @param name what the narrator calls it */
	protected Control(int x, int y, int width, int height, Component name) {
		super(x, y, width, height, name);
	}

	/** @param lit from 0 to 1, how much it stands out at the moment */
	protected abstract void draw(Canvas canvas, float lit);

	protected void press(InputWithModifiers input) {
	}

	/** @param hint a sentence that is shown after a moment, and read by the narrator */
	public Control hint(@Nullable Component hint) {
		this.hint = hint;
		return this;
	}

	public @Nullable Component hint() {
		return this.hint;
	}

	/** @param here whether it can be seen and used at the moment */
	public void show(boolean here) {
		this.visible = here;
	}

	public void place(int x, int y, int width, int height) {
		this.setRectangle(width, height, x, y);
	}

	/** Draws it a little further left while it comes in. @param entered from 0 to 1 */
	public void enter(float entered) {
		this.alpha = entered;
		this.shift = (entered - 1) * 14;
	}

	@Override
	protected final void extractWidgetRenderState(GuiGraphicsExtractor graphics) {
		Canvas canvas = Canvas.of(graphics);
		float before = canvas.fade(this.alpha);
		canvas.move(this.shift, 0);
		this.draw(canvas, this.light.to(canvas, this.isActive() && this.isHighlighted()));
		canvas.moveBack();
		canvas.opacity(before);
		this.handleCursor(graphics);
		//? if <=26.1.2
		//- // The game only offers its own hints here.
		//- this.extractTooltipForNextRenderPass(graphics, mouseX, mouseY);
		//? end
	}

	//? if >=26.2
	@Override
	//? end
	protected void extractTooltipForNextRenderPass(GuiGraphicsExtractor graphics) {
		Component text = this.hint();
		if (text != null && this.isHighlighted()) {
			Hint.offer(graphics, this, text);
		}
	}

	@Override
	public void onClick(MouseButtonEvent event, boolean doubleClick) {
		this.press(event);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (!this.isActive() || !event.isSelection()) {
			return false;
		}
		this.playDownSound(Minecraft.getInstance().getSoundManager());
		this.press(event);
		return true;
	}

	@Override
	protected void updateWidgetNarration(NarrationElementOutput output) {
		this.defaultButtonNarrationText(output);
		//? if <=26.3
		//- this.updateTooltipNarration(output);
		//? end
	}
	//? if <=26.3
	//-
	//- /** Whether it's about to be used: by the mouse that is above it, or by the keyboard that has chosen it. */
	//- public boolean isHighlighted() {
	//- 	net.minecraft.client.InputType last = Minecraft.getInstance().getLastInputType();
	//- 	return last.isMouse() ? this.isHovered() : last.isKeyboard() && this.isFocused();
	//- }
	//? end

	//? if >=26.4
	@Override
	//? end
	protected void updateTooltipNarration(NarrationElementOutput output) {
		Component text = this.hint();
		if (text != null) {
			output.add(NarratedElementType.HINT, text);
		}
	}
}
