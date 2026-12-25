package io.github.dpotentt.potentclient.ui.editor;

import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.draw.Type;
import io.github.dpotentt.potentclient.ui.widget.Control;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/** One of the large buttons in the middle of the screen. The world can be seen through it. */
final class Tile extends Control {
	static final int HEIGHT = 30;

	private final @Nullable Icon icon;
	private final Runnable action;

	/** @param icon is there instead of the name, or nothing */
	Tile(Component name, @Nullable Icon icon, Runnable action) {
		super(0, 0, 0, HEIGHT, name);
		this.icon = icon;
		this.action = action;
	}

	@Override
	public @Nullable Component hint() {
		return this.icon == null ? null : this.getMessage();
	}

	@Override
	protected void press(InputWithModifiers input) {
		this.action.run();
	}

	@Override
	protected void draw(Canvas canvas, float lit) {
		float x = this.getX();
		float y = this.getY();
		float width = this.getWidth();
		float height = this.getHeight();
		canvas.box(x, y, width, height, 7, 0x990B0910);
		if (lit > 0) {
			canvas.box(x, y, width, height, 7, Palette.fade(Palette.FILL, 0.9f * lit));
		}
		canvas.frame(x, y, width, height, 7, Palette.mix(0x4DFFFFFF, 0x99FFFFFF, lit));
		if (this.icon != null) {
			canvas.icon(this.icon, x + width / 2, y + height / 2, 15, Palette.WHITE);
		} else {
			canvas.textCentered(Type.ENTRY, canvas.fit(Type.ENTRY, this.getMessage(), width - 10), x + width / 2, y + height / 2, Palette.WHITE);
		}
	}
}
