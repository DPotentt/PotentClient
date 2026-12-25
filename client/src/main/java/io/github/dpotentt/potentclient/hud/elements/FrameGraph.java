package io.github.dpotentt.potentclient.hud.elements;

import io.github.dpotentt.potentclient.feature.Option;
import io.github.dpotentt.potentclient.feature.Options;
import io.github.dpotentt.potentclient.hud.Anchor;
import io.github.dpotentt.potentclient.hud.HudFrame;
import io.github.dpotentt.potentclient.hud.HudSize;
import io.github.dpotentt.potentclient.hud.Spot;
import io.github.dpotentt.potentclient.performance.FrameTimes;
import io.github.dpotentt.potentclient.performance.Performance;
import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import java.util.Locale;
import net.minecraft.network.chat.Component;

/** How long each of the last frames took. Every stutter is a peak. */
final class FrameGraph extends OwnElement {
	private static final float EDGE = 3;
	private static final float TEXT = 11;

	private final Option.Range frames = this.options.number("graph_frames", 100, 40, 240, 20, Options::whole);
	private final Option.Range height = this.options.number("graph_height", 28, 16, 60, 2, Options::whole);
	private final Option.Range slow = this.options.number("graph_slow", 25, 5, 100, 5, FrameGraph::millis);
	private final Option.Switch numbers = this.options.onOff("graph_numbers", true);
	private final Option.Color color = this.options.color("graph_color", Palette.PURPLE);
	private final Option.Color slowColor = this.options.color("graph_slow_color", Palette.WARNING);
	private final Look look = new Look(this.options, true);
	/** What the top of the graph means, in milliseconds. It follows the frames slowly, so that the graph doesn't jump. */
	private float highest = 10;

	FrameGraph() {
		super("frame_graph", Icon.CHART, Spot.at(Anchor.TOP_RIGHT, -4, 98).shown(false));
	}

	private static Component millis(float number) {
		return Component.literal(Math.round(number) + " ms");
	}

	@Override
	public HudSize size(HudFrame frame) {
		return new HudSize(this.frames.get() + 2 * EDGE, this.height.get() + 2 * EDGE + (this.numbers.on() ? TEXT : 0));
	}

	@Override
	public void draw(HudFrame frame) {
		Canvas canvas = frame.canvas();
		FrameTimes times = Performance.frames();
		int columns = Math.round(this.frames.get());
		boolean example = frame.editing() && times.count() < columns;
		float height = this.height.get();
		HudSize size = this.size(frame);
		this.look.drawBehind(canvas, 0, 0, size.width(), size.height());
		float bottom = size.height() - EDGE;
		float longest = 0;
		float together = 0;
		int shown = example ? columns : Math.min(columns, times.count());
		for (int i = 0; i < shown; i++) {
			float time = example ? example(i) : times.nanos(i) / 1e6f;
			longest = Math.max(longest, time);
			together += time;
			float bar = Math.min(1, time / this.highest) * height;
			canvas.fill(EDGE + columns - 1 - i, bottom - bar, 1, bar, time >= this.slow.get() ? this.slowColor.now() : this.color.now());
		}
		float wanted = Math.max(longest * 1.1f, shown == 0 ? 1 : together / shown * 2);
		this.highest += (wanted - this.highest) * (wanted > this.highest ? 0.3f : 0.02f);
		if (this.numbers.on() && shown > 0) {
			float middle = EDGE + TEXT / 2 - 1;
			this.look.draw(canvas, text(together / shown), EDGE, middle, this.look.text.now());
			this.look.drawRight(canvas, text(longest), size.width() - EDGE, middle,
					longest >= this.slow.get() ? this.slowColor.now() : this.look.label.now());
		}
	}

	private static Component text(float millis) {
		return Component.literal(String.format(Locale.ROOT, "%.1f ms", millis));
	}

	private static float example(int back) {
		return back == 31 ? 27 : 5 + (float) Math.sin(back * 0.9) + (back % 7 == 0 ? 1.5f : 0);
	}
}
