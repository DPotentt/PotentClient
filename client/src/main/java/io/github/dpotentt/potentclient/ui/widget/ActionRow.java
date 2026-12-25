package io.github.dpotentt.potentclient.ui.widget;

import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import java.util.function.Consumer;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.network.chat.Component;

/** Something that happens when it is pressed. */
public class ActionRow extends Row {
	private final Icon icon;
	private final Consumer<InputWithModifiers> action;

	/** @param icon says what will happen: an arrow if another screen opens */
	public ActionRow(Component name, Icon icon, Consumer<InputWithModifiers> action) {
		super(name);
		this.icon = icon;
		this.action = action;
	}

	@Override
	protected void press(InputWithModifiers input) {
		this.action.accept(input);
	}

	@Override
	protected float drawValue(Canvas canvas, float right, float middle, float lit) {
		int color = this.isActive() ? Palette.mix(Palette.MUTED, Palette.PURPLE_LIGHT, lit) : Palette.FAINT;
		canvas.icon(this.icon, right - 5 + 2 * lit, middle, 10, color);
		return right - 12;
	}
}
