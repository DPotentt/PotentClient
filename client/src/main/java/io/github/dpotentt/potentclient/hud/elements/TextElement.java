package io.github.dpotentt.potentclient.hud.elements;

import io.github.dpotentt.potentclient.feature.Option;
import io.github.dpotentt.potentclient.hud.HudFrame;
import io.github.dpotentt.potentclient.hud.HudSize;
import io.github.dpotentt.potentclient.hud.Spot;
import io.github.dpotentt.potentclient.ui.Texts;
import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;
import org.jspecify.annotations.Nullable;

/** One or more lines of text. They are only made again a few times a second, whatever the frame rate is. */
abstract class TextElement extends OwnElement {
	/** Where the name of a value is. */
	enum Labels {
		BEFORE, AFTER, NONE
	}

	enum Side {
		LEFT, CENTER, RIGHT
	}

	private static final float SIDE = 6;
	private static final float ABOVE = 3.5f;

	/** @param color of the value, or 0 for the one that the player has chosen */
	private record Line(@Nullable Component label, Component value, int color) {
	}

	private final int interval;
	protected Look look;
	private @Nullable Option<Labels> labels;
	private Option<Side> side;
	private List<Line> lines = new ArrayList<>();
	private float[] widths = {};
	private float width;
	private long madeAt;
	private boolean madeForExample;
	private float measuredFor;
	private int measuredKind;

	/** @param interval how many milliseconds the lines stay as they are */
	TextElement(String id, Icon icon, Spot start, int interval) {
		super(id, icon, start);
		this.interval = interval;
	}

	/** Adds the options that all of them have. Call it at the end of the constructor. */
	protected final void withLook(boolean labels) {
		this.labels = labels ? this.options.choice("labels", Labels.BEFORE) : null;
		this.look = new Look(this.options, true);
		this.side = this.options.choice("side", Side.LEFT);
	}

	/** Says what there is to show, line by line. @param example whether there is no player, so it has to be made up */
	protected abstract void write(boolean example);

	protected final void line(Component value) {
		this.lines.add(new Line(null, value, 0));
	}

	/** @param label the key of its name among the texts, behind "label." */
	protected final void line(String label, String value) {
		this.line(label, Component.literal(value), 0);
	}

	protected final void line(String label, Component value, int color) {
		this.lines.add(new Line(Texts.of("label." + label), value, color));
	}

	@Override
	public final HudSize size(HudFrame frame) {
		long now = Util.getMillis();
		boolean example = !this.isPlaying();
		boolean make = now - this.madeAt >= this.interval || example != this.madeForExample || frame.editing();
		if (make) {
			List<Line> before = this.lines;
			this.lines = new ArrayList<>(before.size());
			this.madeAt = now;
			this.madeForExample = example;
			this.write(example);
			if (this.lines.isEmpty() && frame.editing()) {
				this.write(true);
			}
			make = !this.lines.equals(before);
		}
		if (this.lines.isEmpty()) {
			return HudSize.NOTHING;
		}
		Canvas canvas = frame.canvas();
		if (make || this.measuredFor != canvas.density() || this.measuredKind != this.look.kind() || frame.editing()) {
			this.measure(canvas);
		}
		return new HudSize(this.width + 2 * SIDE, this.lines.size() * Look.LINE + 2 * ABOVE);
	}

	private void measure(Canvas canvas) {
		this.measuredFor = canvas.density();
		this.measuredKind = this.look.kind();
		this.widths = new float[this.lines.size()];
		this.width = 0;
		for (int i = 0; i < this.widths.length; i++) {
			Line line = this.lines.get(i);
			float value = this.look.width(canvas, line.value);
			this.widths[i] = value + (this.isLabelled(line) ? this.look.width(canvas, line.label) + 4 : 0);
			this.width = Math.max(this.width, this.widths[i]);
		}
	}

	private boolean isLabelled(Line line) {
		return line.label != null && (this.labels == null || this.labels.get() != Labels.NONE);
	}

	@Override
	public final void draw(HudFrame frame) {
		Canvas canvas = frame.canvas();
		if (this.widths.length != this.lines.size()) {
			return;
		}
		this.look.drawBehind(canvas, 0, 0, this.width + 2 * SIDE, this.lines.size() * Look.LINE + 2 * ABOVE);
		float middle = ABOVE + Look.LINE / 2;
		int text = this.look.text.now();
		int label = this.look.label.now();
		for (int i = 0; i < this.widths.length; i++) {
			Line line = this.lines.get(i);
			float room = this.width - this.widths[i];
			float x = SIDE + switch (this.side.get()) {
				case LEFT -> 0;
				case CENTER -> room / 2;
				case RIGHT -> room;
			};
			int color = line.color == 0 ? text : line.color;
			if (!this.isLabelled(line)) {
				this.look.draw(canvas, line.value, x, middle, color);
			} else if (this.labels != null && this.labels.get() == Labels.AFTER) {
				this.look.draw(canvas, line.value, x, middle, color);
				this.look.drawRight(canvas, line.label, x + this.widths[i], middle, label);
			} else {
				this.look.draw(canvas, line.label, x, middle, label);
				this.look.drawRight(canvas, line.value, x + this.widths[i], middle, color);
			}
			middle += Look.LINE;
		}
	}
}
