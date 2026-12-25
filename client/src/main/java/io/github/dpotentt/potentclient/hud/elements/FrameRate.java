package io.github.dpotentt.potentclient.hud.elements;

import io.github.dpotentt.potentclient.feature.Option;
import io.github.dpotentt.potentclient.hud.Anchor;
import io.github.dpotentt.potentclient.hud.Spot;
import io.github.dpotentt.potentclient.performance.Performance;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import net.minecraft.network.chat.Component;

/** Frames in a second, and how slow the slowest ones are. */
final class FrameRate extends TextElement {
	private static final int FRAMES = 1000;

	private final Option.Switch lowest = this.options.onOff("lowest", false);
	private final Option.Switch colored = this.options.onOff("colored", false);

	FrameRate() {
		super("fps", Icon.CHART, Spot.at(Anchor.TOP_LEFT, 4, 4), 250);
		this.withLook(true);
	}

	@Override
	protected void write(boolean example) {
		int fps = this.game.getFps();
		this.line("fps", Component.literal(Integer.toString(fps)), this.color(fps));
		if (this.lowest.on()) {
			int slowest = Performance.frames().slowest(FRAMES);
			this.line("lowest", Component.literal(Integer.toString(slowest)), this.color(slowest));
		}
	}

	private int color(int fps) {
		return this.colored.on() ? Colors.of((fps - 20) / 100f) : 0;
	}
}
