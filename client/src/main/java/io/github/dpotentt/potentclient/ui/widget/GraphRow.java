package io.github.dpotentt.potentclient.ui.widget;

import io.github.dpotentt.potentclient.performance.Summary;
import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.draw.Type;
import java.util.Arrays;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * How long frames took, one after the other from left to right: for every moment the usual ones as a filled area, and the
 * slowest one as a line up from there. Even frames make a low and flat graph.
 */
public final class GraphRow extends Row {
	private static final int HEIGHT = 84;
	private static final int AXIS = 30;
	private static final float TOP = 8, BOTTOM = 6;
	/** Lines for these numbers of frames in a second, as far as they fit. */
	private static final int[] MARKS = {15, 30, 60, 120, 240, 480, 960};

	private final int[] times;
	private final double highest;
	/** A frame that took longer than that is a stutter. */
	private final double stutter;
	private float[] usual = {};
	private float[] slowest = {};

	/** @param times of all frames, in nanoseconds */
	public GraphRow(Component name, int[] times) {
		super(name, HEIGHT);
		this.times = times;
		int[] sorted = times.clone();
		Arrays.sort(sorted);
		// A single frame that took very long would make all others flat. It goes through the top instead.
		double high = sorted.length == 0 ? 1 : sorted[(int) (sorted.length * 0.998)] / 1e6;
		double middle = sorted.length == 0 ? 1 : sorted[sorted.length / 2] / 1e6;
		this.highest = Math.max(high * 1.15, middle * 2);
		this.stutter = Summary.stutter(middle);
	}

	/** Puts together what is in the same column of the picture. */
	private void divide(int columns) {
		this.usual = new float[columns];
		this.slowest = new float[columns];
		long all = Arrays.stream(this.times).asLongStream().sum();
		double step = (double) all / columns;
		int frame = 0;
		double passed = 0;
		for (int column = 0; column < columns; column++) {
			long sum = 0;
			int longest = 0;
			int count = 0;
			while (frame < this.times.length && (count == 0 || passed + this.times[frame] / 2.0 < step * (column + 1))) {
				// One long frame fills many columns.
				if (count == 0 && passed >= step * (column + 1)) {
					break;
				}
				sum += this.times[frame];
				longest = Math.max(longest, this.times[frame]);
				passed += this.times[frame++];
				count++;
			}
			this.usual[column] = count == 0 ? column == 0 ? 0 : this.usual[column - 1] : sum / 1e6f / count;
			this.slowest[column] = count == 0 ? column == 0 ? 0 : this.slowest[column - 1] : longest / 1e6f;
		}
	}

	@Override
	protected void draw(Canvas canvas, float lit) {
		float left = this.getX() + AXIS;
		float right = this.getRight() - 4;
		float bottom = this.getBottom() - BOTTOM;
		float height = this.getHeight() - TOP - BOTTOM;
		canvas.box(this.getX() + 2, this.getY() + 1.5f, this.getWidth() - 4, this.getHeight() - 3, 4, 0x14FFFFFF);
		int columns = Math.max(1, (int) (right - left));
		if (this.usual.length != columns) {
			this.divide(columns);
		}
		float lastMark = Float.NEGATIVE_INFINITY;
		for (int mark : MARKS) {
			float y = canvas.snap(bottom - this.high(1000f / mark) * height);
			if (1000.0 / mark < this.highest && y - lastMark > 11 && bottom - y > 5) {
				canvas.fill(left, y, right - left, canvas.hairline(), 0x24FFFFFF);
				Component text = Component.literal(Integer.toString(mark));
				canvas.text(Type.SMALL, text, left - 5 - canvas.width(Type.SMALL, text), y, Palette.FAINT);
				lastMark = y;
			}
		}
		for (int i = 0; i < columns; i++) {
			float usual = this.high(this.usual[i]) * height;
			float slowest = this.high(this.slowest[i]) * height;
			canvas.fill(left + i, bottom - usual, 1, usual, Palette.FILL);
			if (slowest > usual) {
				canvas.fill(left + i, bottom - slowest, 1, slowest - usual, this.slowest[i] > this.stutter ? Palette.WARNING : 0x80C084FC);
			}
		}
	}

	private float high(float millis) {
		return (float) Math.min(1, millis / this.highest);
	}

	@Override
	protected float drawValue(Canvas canvas, float right, float middle, float lit) {
		return right;
	}

	@Override
	public int matches(String[] words) {
		return 0;
	}

	@Override
	protected void handleCursor(GuiGraphicsExtractor graphics) {
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		return false;
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		return false;
	}

	@Override
	protected void updateWidgetNarration(NarrationElementOutput output) {
		output.add(NarratedElementType.TITLE, this.getMessage());
	}
}
