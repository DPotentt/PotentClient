package io.github.dpotentt.potentclient.hud.elements;

import io.github.dpotentt.potentclient.feature.Option;
import io.github.dpotentt.potentclient.hud.Anchor;
import io.github.dpotentt.potentclient.hud.Spot;
import io.github.dpotentt.potentclient.ui.draw.Icon;

/** How often the mouse buttons are clicked in a second. */
final class ClickRate extends TextElement {
	private final Option.Switch right = this.options.onOff("right_button", true);

	ClickRate() {
		super("cps", Icon.MOUSE, Spot.at(Anchor.TOP_LEFT, 4, 100).shown(false), 50);
		this.withLook(true);
	}

	@Override
	protected void write(boolean example) {
		String left = Integer.toString(example ? 7 : Presses.ATTACK.perSecond());
		this.line("cps", this.right.on() ? left + " | " + (example ? 2 : Presses.USE.perSecond()) : left);
	}
}
