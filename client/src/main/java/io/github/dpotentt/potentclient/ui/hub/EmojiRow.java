package io.github.dpotentt.potentclient.ui.hub;

import io.github.dpotentt.potentclient.features.Waypoint;
import io.github.dpotentt.potentclient.features.Waypoints;
import io.github.dpotentt.potentclient.ui.Texts;
import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.GameText;
import io.github.dpotentt.potentclient.ui.draw.Motion;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.draw.Type;
import io.github.dpotentt.potentclient.ui.widget.Row;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/** Emojis to choose from, because they are hard to type. A click opens all of them below it, and a click on the chosen one takes it away again. */
final class EmojiRow extends Row {
	/** All of them are in the letters that come with the game. The list has them as text, one after the other. */
	private static final List<String> ALL = (Waypoint.SKULL
			+ "🏠🏡🏰🚪🛏📦💎💰👑🔑🔒⛏⚔🛡🗡🏹🎣⚓⛵🚩🏁⭐★❤🔥💧🌊🌲🌳🌴🌸🍄🌾🍎🎃⛰🌋🏝🏜🌙❄⚡🐄🐖🐑🐔🐟🐝🐺🐱🐉🕷🕸👻👾👽🔔🎵🧭👁😈❗❓✔✖")
			.codePoints().mapToObj(Character::toString).toList();
	private static final int CELL = 19;
	private static final int GAP = 3;

	private final Supplier<String> now;
	private final Consumer<String> change;
	private final Motion opening = new Motion(0, 0.06f);
	private boolean open;

	/** @param now what stands for the place, which may also be letters @param change is given nothing if the emoji is taken away */
	EmojiRow(Component name, Supplier<String> now, Consumer<String> change) {
		super(name);
		this.now = now;
		this.change = change;
	}

	private int columns(int width) {
		return Math.max(1, (width - 2 * PADDING) / CELL);
	}

	private int heightFor(int width) {
		int columns = this.columns(width);
		return this.open ? HEIGHT + GAP + (ALL.size() + columns - 1) / columns * CELL + 2 * GAP : HEIGHT;
	}

	@Override
	protected void fitTo(Canvas canvas, int width) {
		this.setHeight(this.heightFor(width));
	}

	@Override
	protected void press(InputWithModifiers input) {
		this.open = !this.open;
		this.setHeight(this.heightFor(this.getWidth()));
	}

	/** @return the number of the one at a place, or -1 */
	private int at(double x, double y) {
		int columns = this.columns(this.getWidth());
		int column = (int) Math.floor((x - this.getX() - PADDING) / CELL);
		int line = (int) Math.floor((y - this.getY() - HEIGHT - GAP) / CELL);
		int number = line * columns + column;
		return column >= 0 && column < columns && line >= 0 && number < ALL.size() ? number : -1;
	}

	@Override
	public void onClick(MouseButtonEvent event, boolean doubleClick) {
		if (event.y() < this.getY() + HEIGHT) {
			this.press(event);
			return;
		}
		int number = this.at(event.x(), event.y());
		if (number >= 0) {
			String emoji = ALL.get(number);
			this.change.accept(emoji.equals(this.now.get()) ? "" : emoji);
		}
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (this.isActive() && (event.isLeft() || event.isRight())) {
			int before = ALL.indexOf(this.now.get());
			int next = before < 0 ? event.isLeft() ? ALL.size() - 1 : 0 : before + (event.isLeft() ? -1 : 1);
			this.change.accept(ALL.get(Math.floorMod(next, ALL.size())));
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	protected void draw(Canvas canvas, float lit) {
		float opened = this.opening.to(canvas, this.open);
		float middle = this.getY() + HEIGHT / 2f;
		int mouseX = canvas.graphics().mouseX();
		int mouseY = canvas.graphics().mouseY();
		if (lit > 0 && mouseY < this.getY() + HEIGHT) {
			canvas.box(this.getX() + 2, this.getY() + 1.5f, this.getWidth() - 4, HEIGHT - 3, 4, Palette.fade(0x1FFFFFFF, lit));
		}
		float end = this.drawValue(canvas, this.getRight() - PADDING, middle, lit);
		this.drawName(canvas, Type.BODY, this.getX() + PADDING, end - 6, middle, Palette.mix(0xFFD9D5E4, Palette.WHITE, lit));
		if (!this.open) {
			return;
		}
		float before = canvas.fade(opened);
		int columns = this.columns(this.getWidth());
		int pointed = this.isHovered() ? this.at(mouseX, mouseY) : -1;
		String chosen = this.now.get();
		for (int i = 0; i < ALL.size(); i++) {
			float left = this.getX() + PADDING + i % columns * CELL;
			float top = this.getY() + HEIGHT + GAP + i / columns * CELL;
			boolean isChosen = ALL.get(i).equals(chosen);
			if (isChosen || i == pointed) {
				canvas.box(left, top, CELL - 1, CELL - 1, 4, isChosen ? Palette.PURPLE : 0x26FFFFFF);
			}
			Waypoints.drawPicture(canvas, ALL.get(i), left + (CELL - 1) / 2f, top + (CELL - 1) / 2f, isChosen || i == pointed ? Palette.WHITE : 0xFFD9D5E4);
		}
		canvas.opacity(before);
	}

	@Override
	protected float drawValue(Canvas canvas, float right, float middle, float lit) {
		int color = Palette.mix(Palette.MUTED, Palette.TEXT, lit);
		String chosen = this.now.get();
		if (GameText.isPicture(chosen)) {
			Waypoints.drawPicture(canvas, chosen, right - 8, middle, color);
			return right - 16;
		}
		Component none = Texts.of("waypoints.emoji.choose");
		float width = canvas.width(Type.BODY, none);
		canvas.text(Type.BODY, none, right - width, middle, color);
		return right - width;
	}

	@Override
	protected void updateWidgetNarration(NarrationElementOutput output) {
		output.add(NarratedElementType.TITLE, CommonComponents.optionNameValue(this.getMessage(), Component.literal(this.now.get())));
		output.add(NarratedElementType.USAGE, Texts.of("waypoints.emoji.usage"));
	}
}
