package io.github.dpotentt.potentclient.ui.menu;

import io.github.dpotentt.potentclient.ui.Texts;
import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.draw.Paint;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.draw.Type;
import io.github.dpotentt.potentclient.ui.widget.HexButton;
import net.minecraft.client.gui.components.AbstractButton;
//? if >=26.2
import net.minecraft.client.gui.components.FriendsButton;
//? end
import net.minecraft.network.chat.Component;

/** Presses a small button of the game. */
final class GameIcon extends HexButton {
	private final AbstractButton button;

	GameIcon(Icon icon, AbstractButton button) {
		super(0, 0, icon, Texts.withoutDots(button.getMessage()), button::onPress);
		this.button = button;
	}

	@Override
	public Component hint() {
		Component hint = GameButtons.hint(this.button);
		return hint == null ? this.getMessage() : hint;
	}

	@Override
	protected void draw(Canvas canvas, float lit) {
		this.active = this.button.active;
		super.draw(canvas, lit);
		//? if >=26.2
		if (this.button instanceof FriendsButton friends && this.active && friends.incomingRequestCount > 0) {
			float x = this.getRight() - 3;
			float y = this.getY() + 4;
			canvas.hexagon(x, y, 12, Paint.BRAND, Paint.of(0));
			String count = friends.incomingRequestCount > 9 ? "9+" : Integer.toString(friends.incomingRequestCount);
			canvas.textCentered(Type.SMALL, Component.literal(count), x, y, Palette.WHITE);
		}
		//? end
		if (GameButtons.hasDraft(this.button)) {
			canvas.hexagon(this.getRight() - 4, this.getY() + 5, 6, Paint.of(Palette.WARNING), Paint.of(0));
		}
	}
}
