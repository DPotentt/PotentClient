package io.github.dpotentt.potentclient.hud.elements;

import io.github.dpotentt.potentclient.OwnKeys;
import io.github.dpotentt.potentclient.feature.Option;
import io.github.dpotentt.potentclient.hud.Anchor;
import io.github.dpotentt.potentclient.hud.Spot;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import java.util.Locale;
import net.minecraft.client.KeyMapping;
import net.minecraft.util.Util;

/** Counts the time from one press of its key to the next. */
final class StopwatchElement extends TextElement {
	static final KeyMapping START = OwnKeys.make("stopwatch", OwnKeys.NONE);
	static final KeyMapping RESET = OwnKeys.make("stopwatch_reset", OwnKeys.NONE);

	private final Option.Switch precise = this.options.onOff("precise", true);
	/** When it was started, or 0 while it stands still. */
	private static long since;
	private static long before;

	StopwatchElement() {
		super("stopwatch", Icon.STOPWATCH, Spot.at(Anchor.TOP, 0, 24).shown(false), 30);
		this.withLook(false);
	}

	static void checkKeys() {
		while (START.consumeClick()) {
			long now = Util.getMillis();
			if (since == 0) {
				since = now;
			} else {
				before += now - since;
				since = 0;
			}
		}
		while (RESET.consumeClick()) {
			before = 0;
			since = since == 0 ? 0 : Util.getMillis();
		}
	}

	@Override
	protected void write(boolean example) {
		long time = example ? 83_450 : before + (since == 0 ? 0 : Util.getMillis() - since);
		String text = SmallTexts.duration(time / 1000);
		this.line("stopwatch", this.precise.on() ? text + String.format(Locale.ROOT, ".%02d", time / 10 % 100) : text);
	}
}
