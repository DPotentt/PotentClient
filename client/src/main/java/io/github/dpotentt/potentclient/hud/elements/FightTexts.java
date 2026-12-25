package io.github.dpotentt.potentclient.hud.elements;

import io.github.dpotentt.potentclient.hud.Anchor;
import io.github.dpotentt.potentclient.hud.Spot;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import java.util.Locale;

/** What Fight knows, as elements. */
final class FightTexts {
	private FightTexts() {
	}

	static final class Combo extends TextElement {
		Combo() {
			super("combo", Icon.SWORD, Spot.at(Anchor.CENTER, 0, 40).shown(false), 50);
			this.withLook(true);
		}

		@Override
		protected void write(boolean example) {
			int hits = example ? 4 : Fight.hits();
			if (hits > 1) {
				this.line("combo", Integer.toString(hits));
			}
		}
	}

	static final class Reach extends TextElement {
		Reach() {
			super("reach", Icon.TARGET, Spot.at(Anchor.CENTER, 0, 60).shown(false), 50);
			this.withLook(true);
		}

		@Override
		protected void write(boolean example) {
			double distance = example ? 2.87 : Fight.distance();
			if (distance >= 0) {
				this.line("reach", String.format(Locale.ROOT, "%.2f", distance));
			}
		}
	}
}
