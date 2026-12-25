package io.github.dpotentt.potentclient.ui.widget;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Motion;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractContainerWidget;
//? if >=26.1
import net.minecraft.client.gui.components.AbstractScrollArea;
//? end
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/** Rows below each other, on a common background for every heading, and cards next to each other. It scrolls if there are more than fit. */
public final class ScrollList extends AbstractContainerWidget {
	private static final int WHEEL = 34;
	private static final int BAR = 3;
	/** For the bar at the right side of the rows, also while there is none. */
	public static final int BAR_ROOM = 7;
	/** Free space at the end, so that the last row isn't at the very edge. */
	public static final int END = 8;

	private final Motion position = new Motion(0, 0.045f);
	private final Motion barLight = new Motion(0, 0.08f);
	private final boolean ownBackground;
	private List<? extends Row> rows = List.of();
	/** Where the rows are, seen from the upper left corner of the first one. */
	private int[] lefts = {};
	private int[] tops = {};
	private int cardWidth;
	/** How far from the end it should be when it is drawn next, or less than 0. */
	private double fromEnd = -1;

	public ScrollList(Component name) {
		this(name, true);
	}

	/** @param ownBackground whether it draws something behind its rows, or is on a card already */
	public ScrollList(Component name, boolean ownBackground) {
		//? if >=26.1
		super(0, 0, 0, 0, name, AbstractScrollArea.defaultSettings(WHEEL));
		//? else
		//- super(0, 0, 0, 0, name);
		//? end
		this.ownBackground = ownBackground;
	}

	public void place(int x, int y, int width, int height) {
		this.setRectangle(width, height, x, y);
		this.refreshScrollAmount();
		this.position.set((float) this.scrollAmount());
	}

	/** Shows other rows, from the first one on. */
	public void show(List<? extends Row> rows) {
		this.setFocused(null);
		this.rows = rows;
		this.setScrollAmount(0);
		this.position.set(0);
	}

	/** Is there at once, without gliding. */
	public void jumpTo(double scrolled) {
		this.setScrollAmount(scrolled);
		this.position.set((float) this.scrollAmount());
	}

	/** Whether the last row can be seen. */
	public boolean isAtEnd() {
		return this.fromEnd == 0 || this.scrollAmount() >= this.maxScrollAmount() - 2;
	}

	/** Shows the last rows as soon as it is known how high they are. */
	public void goToEnd() {
		this.fromEnd = 0;
	}

	/** Stays where it is, although rows will be added before the ones that are visible. */
	public void keepEnd() {
		this.fromEnd = this.maxScrollAmount() - this.scrollAmount();
	}

	/** Shows the rows without going back to the first one. */
	public void update(List<? extends Row> rows) {
		if (this.getFocused() instanceof Row row && !rows.contains(row)) {
			this.setFocused(null);
		}
		this.rows = rows;
		this.refreshScrollAmount();
	}

	public List<? extends Row> rows() {
		return this.rows;
	}

	@Override
	public List<? extends GuiEventListener> children() {
		return this.rows;
	}

	/** @return how high it would have to be to show everything, if it were this wide */
	public int wantedHeight(Canvas canvas, int width) {
		this.rows.forEach(row -> row.fitTo(canvas, width - BAR_ROOM));
		return this.arrange(width - BAR_ROOM) + END;
	}

	@Override
	protected int contentHeight() {
		return this.arrange(this.width - BAR_ROOM) + END;
	}

	/** Finds the places for all rows. @return how high everything is */
	private int arrange(int width) {
		int count = this.rows.size();
		if (this.tops.length != count) {
			this.tops = new int[count];
			this.lefts = new int[count];
		}
		int columns = Card.columns(width);
		this.cardWidth = (width - (columns - 1) * Card.GAP) / columns;
		int column = 0;
		int y = 0;
		for (int i = 0; i < count; i++) {
			Row row = this.rows.get(i);
			Row next = i + 1 < count ? this.rows.get(i + 1) : null;
			this.lefts[i] = column * (this.cardWidth + Card.GAP);
			this.tops[i] = y;
			if (row instanceof Card && next instanceof Card && column + 1 < columns) {
				column++;
			} else {
				column = 0;
				boolean apart = row instanceof Card || next instanceof Card;
				y += row.getHeight() + (apart && next != null && !(row instanceof Heading) && !(next instanceof Heading) ? Card.GAP : 0);
			}
		}
		return y;
	}

	/** @return how far the row is below the beginning of the list, wherever that has been scrolled to */
	public int topOf(Row row) {
		this.arrange(this.width - BAR_ROOM);
		return this.tops[this.rows.indexOf(row)];
	}

	//? if >=26.1
	@Override
	public int scrollbarWidth() {
		return BAR_ROOM;
	}
	//? else
	//- @Override
	//- protected double scrollRate() {
	//- 	return WHEEL;
	//- }
	//? end

	@Override
	protected void extractWidgetRenderState(GuiGraphicsExtractor graphics) {
		Canvas canvas = Canvas.of(graphics);
		int width = this.width - BAR_ROOM;
		this.rows.forEach(row -> row.fitTo(canvas, width));
		this.refreshScrollAmount();
		if (this.fromEnd >= 0) {
			this.jumpTo(this.maxScrollAmount() - this.fromEnd);
			this.fromEnd = -1;
		}
		float scrolled = this.position.to(canvas, (float) this.scrollAmount());
		int whole = (int) Math.floor(scrolled);
		int y = this.getY() - whole;

		canvas.clip(this.getX(), this.getY(), this.width, this.height);
		canvas.move(0, whole - scrolled);
		int first = y;
		for (int i = 0; i < this.rows.size(); i++) {
			Row row = this.rows.get(i);
			row.place(this.getX() + this.lefts[i], y + this.tops[i], row instanceof Card ? this.cardWidth : width, row.getHeight());
			if (!row.standsAlone()) {
				if (i == 0 || this.rows.get(i - 1).standsAlone()) {
					first = row.getY();
				}
				if (i == this.rows.size() - 1 || this.rows.get(i + 1).standsAlone()) {
					this.drawBehind(canvas, first, row.getBottom(), width);
				}
			}
		}
		for (int i = 0; i < this.rows.size(); i++) {
			Row row = this.rows.get(i);
			if (row.getBottom() <= this.getY() || row.getY() >= this.getBottom()) {
				row.stopHovering();
				continue;
			}
			if (i > 0 && !row.standsAlone() && !this.rows.get(i - 1).standsAlone()) {
				canvas.fill(row.getX() + 8, row.getY(), width - 16, canvas.hairline(), 0x0FFFFFFF);
			}
			row.extractRenderState(graphics);
		}
		canvas.moveBack();
		canvas.unclip();
		this.drawBar(canvas, scrolled);
	}

	private void drawBehind(Canvas canvas, int top, int bottom, int width) {
		// Far outside of what can be seen, it only needs to look as if it went on.
		int from = Math.max(top, this.getY() - 20);
		int to = Math.min(bottom, this.getBottom() + 20);
		if (from < to && this.ownBackground) {
			canvas.card(this.getX(), from, width, to - from, 6, 0x99120F1A, 0x14FFFFFF);
		}
	}

	private void drawBar(Canvas canvas, float scrolled) {
		if (!this.scrollable()) {
			return;
		}
		boolean near = this.isOverScrollbar(canvas.graphics().mouseX(), canvas.graphics().mouseY())
				&& Minecraft.getInstance().getLastInputType().isMouse();
		float light = this.barLight.to(canvas, near);
		float size = this.scrollerHeight();
		float y = this.getY() + (this.height - size) * scrolled / this.maxScrollAmount();
		canvas.box(this.getRight() - BAR, y, BAR, size, BAR / 2f, Palette.mix(0x33FFFFFF, Palette.PURPLE_LIGHT, light));
	}

	/** With the keyboard, the row that comes next may be outside of what is visible. */
	@Override
	public void setFocused(@Nullable GuiEventListener focused) {
		super.setFocused(focused);
		if (focused instanceof Row row && Minecraft.getInstance().getLastInputType().isKeyboard()) {
			int top = this.topOf(row);
			int margin = Row.HEIGHT + 4;
			if (top - margin < this.scrollAmount()) {
				this.setScrollAmount(top - margin);
			} else if (top + row.getHeight() + margin > this.scrollAmount() + this.height) {
				this.setScrollAmount(top + row.getHeight() + margin - this.height);
			}
		}
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (super.keyPressed(event)) {
			return true;
		}
		int step = Math.max(Row.HEIGHT, this.height - 2 * Row.HEIGHT);
		switch (event.key()) {
			case InputConstants.KEY_PAGEUP -> this.setScrollAmount(this.scrollAmount() - step);
			case InputConstants.KEY_PAGEDOWN -> this.setScrollAmount(this.scrollAmount() + step);
			case InputConstants.KEY_HOME -> this.setScrollAmount(0);
			case InputConstants.KEY_END -> this.setScrollAmount(this.maxScrollAmount());
			default -> {
				return false;
			}
		}
		return true;
	}

	@Override
	protected void updateWidgetNarration(NarrationElementOutput output) {
		for (Row row : this.rows) {
			if (row.isHighlighted()) {
				row.updateNarration(output);
				return;
			}
		}
	}

	public void tick() {
		this.rows.forEach(Row::tick);
	}
}
