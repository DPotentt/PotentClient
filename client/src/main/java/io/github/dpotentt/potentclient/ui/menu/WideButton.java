package io.github.dpotentt.potentclient.ui.menu;


import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.draw.Type;
import io.github.dpotentt.potentclient.ui.widget.Control;
import java.util.function.Consumer;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/** One of the large buttons in the middle of the main menu. */
final class WideButton extends Control {
	private static final int ICON_ROOM = 26;

	private final Consumer<InputWithModifiers> action;
	private final @Nullable AbstractButton button;
	private final @Nullable Icon icon;
	private float taken;

	private WideButton(@Nullable Icon icon, Component name, @Nullable AbstractButton button, Consumer<InputWithModifiers> action) {
		super(0, 0, 0, 0, name);
		this.icon = icon;
		this.button = button;
		this.action = action;
	}

	/** @param button of the game, which is pressed */
	static WideButton of(@Nullable Icon icon, Component name, AbstractButton button) {
		return new WideButton(icon, name, button, button::onPress);
	}

	static WideButton of(@Nullable Icon icon, Component name, Runnable action) {
		return new WideButton(icon, name, null, input -> action.run());
	}

	/** How wide it has to be for its words. */
	static int widthOf(Component name) {
		return Math.round(Canvas.measure(Type.TITLE, name)) + 2 * ICON_ROOM;
	}

	/** Leaves room at the right end for something that is drawn over it. */
	void leave(float room) {
		this.taken = room;
	}

	@Override
	protected void press(InputWithModifiers input) {
		this.action.accept(input);
	}

	@Override
	public @Nullable Component hint() {
		return this.button == null ? super.hint() : GameButtons.hint(this.button);
	}

	@Override
	protected void draw(Canvas canvas, float lit) {
		if (this.button != null) {
			this.active = this.button.active;
		}
		float x = this.getX();
		float y = this.getY();
		float width = this.getWidth();
		float height = this.getHeight();
		float middle = y + height / 2;
		canvas.box(x, y, width, height, 6, this.isActive() ? 0xC40B0910 : 0x8C0B0910);
		if (lit > 0) {
			canvas.box(x, y, width, height, 6, Palette.fade(Palette.FILL, 0.92f * lit));
		}
		canvas.frame(x, y, width, height, 6, Palette.mix(Palette.LINE_LIT, 0x66FFFFFF, lit));

		int color = this.isActive() ? Palette.WHITE : Palette.FAINT;
		float start = x + 8;
		if (this.icon != null) {
			canvas.icon(this.icon, x + ICON_ROOM / 2f + 1, middle, Math.min(13, height - 4),
					this.isActive() ? Palette.mix(Palette.PURPLE_LIGHT, Palette.WHITE, lit) : Palette.FAINT);
			start = x + ICON_ROOM;
		}
		float end = x + width - Math.max(8, this.taken);
		float words = Math.min(canvas.width(Type.TITLE, this.getMessage()), end - start);
		// In the middle of the button, unless something is in the way.
		float textX = Math.clamp(x + (width - words) / 2, start, Math.max(start, end - words));
		canvas.text(Type.TITLE, canvas.fit(Type.TITLE, this.getMessage(), end - start), textX, middle, color);
	}
}
