package io.github.dpotentt.potentclient.ui.editor;

import io.github.dpotentt.potentclient.hud.HudItem;
import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.widget.Pill;
import io.github.dpotentt.potentclient.ui.widget.ToggleRow;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.client.input.MouseButtonEvent;

/** An element in the list of all elements. The switch shows or hides it, and everything else opens its settings. */
final class ItemRow extends ToggleRow {
	private final Runnable open;

	ItemRow(HudItem item, Runnable toggle, Runnable open) {
		super(item.element().name(), () -> item.spot().visible(), toggle);
		this.open = open;
		this.hint(item.element().explanation());
	}

	@Override
	public void onClick(MouseButtonEvent event, boolean doubleClick) {
		if (event.x() >= this.getRight() - PADDING - Pill.WIDTH - 4) {
			this.toggle();
		} else {
			this.open.run();
		}
	}

	@Override
	protected void press(InputWithModifiers input) {
		this.open.run();
	}

	@Override
	protected float drawValue(Canvas canvas, float right, float middle, float lit) {
		float left = super.drawValue(canvas, right, middle, lit);
		canvas.icon(Icon.SLIDERS, left - 11, middle, 9, Palette.mix(Palette.FAINT, Palette.PURPLE_LIGHT, lit));
		return left - 18;
	}
}
