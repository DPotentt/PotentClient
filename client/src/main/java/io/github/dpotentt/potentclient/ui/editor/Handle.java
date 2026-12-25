package io.github.dpotentt.potentclient.ui.editor;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.cursor.CursorTypes;
import io.github.dpotentt.potentclient.hud.HudBox;
import io.github.dpotentt.potentclient.hud.HudItem;
import io.github.dpotentt.potentclient.hud.Spot;
import io.github.dpotentt.potentclient.ui.Texts;
import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.draw.Motion;
import io.github.dpotentt.potentclient.ui.draw.Paint;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.draw.Type;
import io.github.dpotentt.potentclient.ui.widget.Control;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.network.chat.Component;

/** The frame around an element in the editor. The mouse and the keyboard move and resize the element with it. */
final class Handle extends Control {
	private static final float STEP = 0.05f;
	/** How far away from a corner the mouse still takes it. */
	private static final float CORNER = 5;
	/** Tiny elements can be caught a little outside as well. */
	private static final float EASY = 12;
	private static final float LABEL = 13;
	/** From the element to its label. */
	private static final float AWAY = 5;
	private static final float EDGE = 4;
	private static final int KEY_PLUS = '+';
	private static final int KEY_EQUALS = '=';
	private static final int KEY_MINUS = '-';
	//? if >=26.3
	private static final int KEYPAD_MINUS = 0x40000056;
	private static final int KEYPAD_PLUS = 0x40000057;
	//? else
	//- private static final int KEYPAD_MINUS = 333;
	//- private static final int KEYPAD_PLUS = InputConstants.KEY_ADD;
	//? end

	/** What the mouse does while its button is down. */
	private enum Grip {
		NOTHING, MOVE, SCALE
	}

	private final HudEditor editor;
	private final HudItem item;
	private final Motion chosen = new Motion(0, 0.05f);
	private HudBox box = new HudBox(0, 0, 0, 0);
	private Grip grip = Grip.NOTHING;
	private HudBox boxBefore = this.box;
	private float scaleBefore = 1;
	private double fromX;
	private double fromY;
	private boolean atLeft;
	private boolean atTop;
	private boolean hasMoved;

	Handle(HudEditor editor, HudItem item) {
		super(0, 0, 0, 0, item.element().name());
		this.editor = editor;
		this.item = item;
	}

	HudItem item() {
		return this.item;
	}

	HudBox box() {
		return this.box;
	}

	/** The element with everything around it that belongs to it. */
	HudBox wholeBox() {
		float above = this.isChosen() ? AWAY + LABEL : EDGE;
		return new HudBox(this.box.left() - EDGE, this.box.top() - above, this.box.width() + 2 * EDGE, this.box.height() + above + EDGE);
	}

	/** Called for every picture with the place of the element. */
	void follow(HudBox now) {
		this.box = now;
		int left = (int) Math.floor(now.left());
		int top = (int) Math.floor(now.top());
		this.place(left, top, (int) Math.ceil(now.right()) - left, (int) Math.ceil(now.bottom()) - top);
	}

	private boolean isChosen() {
		return this.editor.chosen() == this.item;
	}

	@Override
	protected boolean areCoordinatesInRectangle(double x, double y) {
		return this.contains(x, y) && !this.editor.isCovered(this, x, y);
	}

	/** Whether this is its place, even if something else is above it. */
	boolean contains(double x, double y) {
		float extra = this.isChosen() ? CORNER : 0;
		float extraX = Math.max(extra, (EASY - this.box.width()) / 2);
		float extraY = Math.max(extra, (EASY - this.box.height()) / 2);
		return x >= this.box.left() - extraX && x < this.box.right() + extraX
				&& y >= this.box.top() - extraY && y < this.box.bottom() + extraY;
	}

	private boolean isAtCorner(double x, double y) {
		return this.isChosen()
				&& Math.min(Math.abs(x - this.box.left()), Math.abs(x - this.box.right())) <= CORNER
				&& Math.min(Math.abs(y - this.box.top()), Math.abs(y - this.box.bottom())) <= CORNER;
	}

	@Override
	protected boolean isValidClickButton(MouseButtonInfo button) {
		return button.isLeftMouse() || button.isRightMouse();
	}

	/** Taking something isn't pressing it. */
	@Override
	public void playDownSound(SoundManager sounds) {
	}

	@Override
	public void onClick(MouseButtonEvent event, boolean doubleClick) {
		boolean corner = this.isAtCorner(event.x(), event.y());
		this.editor.choose(this.item);
		if (event.buttonInfo().isRightMouse() || doubleClick) {
			this.editor.openOptions(this.item);
			return;
		}
		this.grip = corner ? Grip.SCALE : Grip.MOVE;
		this.boxBefore = this.box;
		this.scaleBefore = this.item.spot().scale();
		this.fromX = event.x();
		this.fromY = event.y();
		this.atLeft = event.x() < this.box.left() + this.box.width() / 2;
		this.atTop = event.y() < this.box.top() + this.box.height() / 2;
		this.hasMoved = false;
	}

	@Override
	protected void onDrag(MouseButtonEvent event, double dx, double dy) {
		float x = (float) (event.x() - this.fromX);
		float y = (float) (event.y() - this.fromY);
		if (this.grip == Grip.NOTHING || !this.hasMoved && Math.hypot(x, y) < 1) {
			return;
		}
		if (!this.hasMoved) {
			this.hasMoved = true;
			this.editor.startMoving(this.item);
		}
		// The event only knows which keys were down when the mouse button went down.
		boolean freely = Minecraft.getInstance().hasControlDown();
		if (this.grip == Grip.MOVE) {
			this.editor.move(this.item, this.boxBefore.at(this.boxBefore.left() + x, this.boxBefore.top() + y), !freely);
		} else {
			this.scaleTo(x, y, !freely);
		}
	}

	/** The corner follows the mouse, and the one across stays where it is. */
	private void scaleTo(float x, float y, boolean inSteps) {
		HudBox was = this.boxBefore;
		float width = was.width() + (this.atLeft ? -x : x);
		float height = was.height() + (this.atTop ? -y : y);
		float grown = (width * was.width() + height * was.height()) / (was.width() * was.width() + was.height() * was.height());
		float scale = this.scaleBefore * grown;
		if (inSteps) {
			scale = Math.round(scale / STEP) * STEP;
		}
		Spot spot = this.item.spot().scaled(scale);
		float real = spot.scale() / this.scaleBefore;
		width = was.width() * real;
		height = was.height() * real;
		this.item.spot(spot);
		this.editor.move(this.item, new HudBox(this.atLeft ? was.right() - width : was.left(),
				this.atTop ? was.bottom() - height : was.top(), width, height), false);
	}

	@Override
	public void onRelease(MouseButtonEvent event) {
		this.grip = Grip.NOTHING;
		if (this.hasMoved) {
			this.hasMoved = false;
			this.editor.stopMoving();
		}
	}

	@Override
	public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
		if (scrollY == 0 || this.grip != Grip.NOTHING) {
			return false;
		}
		this.editor.choose(this.item);
		this.scaleBy(scrollY > 0 ? STEP : -STEP);
		return true;
	}

	private void scaleBy(float step) {
		this.editor.change("scale", this.item, spot -> spot.scaled(Math.round((spot.scale() + step) / STEP) * STEP));
	}

	private void nudge(float x, float y) {
		this.editor.nudge(this.item, x, y);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		float step = event.hasShiftDown() ? 10 : 1;
		if (event.isLeft()) {
			this.nudge(-step, 0);
		} else if (event.isRight()) {
			this.nudge(step, 0);
		} else if (event.isUp()) {
			this.nudge(0, -step);
		} else if (event.isDown()) {
			this.nudge(0, step);
		} else if (event.isSelection()) {
			this.editor.openOptions(this.item);
		} else if (event.key() == InputConstants.KEY_DELETE || event.key() == InputConstants.KEY_BACKSPACE) {
			this.editor.change("hide", this.item, spot -> spot.shown(false));
		} else {
			switch (event.shortcutKey()) {
				case KEY_PLUS, KEY_EQUALS, KEYPAD_PLUS -> this.scaleBy(STEP);
				case KEY_MINUS, KEYPAD_MINUS -> this.scaleBy(-STEP);
				default -> {
					return false;
				}
			}
		}
		return true;
	}

	/** The keyboard has come to it. */
	@Override
	public void setFocused(boolean focused) {
		super.setFocused(focused);
		if (focused) {
			this.editor.choose(this.item);
		}
	}

	@Override
	protected void draw(Canvas canvas, float lit) {
		float on = this.chosen.to(canvas, this.isChosen());
		float light = Math.max(on, lit);
		if (this.item.hasFailed()) {
			this.drawFailed(canvas);
		}
		canvas.fill(this.box.left(), this.box.top(), this.box.width(), this.box.height(), Palette.fade(0x1FA855F7, light));
		canvas.frame(this.box.left(), this.box.top(), this.box.width(), this.box.height(), 0,
				Palette.mix(0x59FFFFFF, Palette.PURPLE_LIGHT, light));
		if (on > 0) {
			for (int corner = 0; corner < 4; corner++) {
				canvas.hexagon(corner % 2 == 0 ? this.box.left() : this.box.right(), corner < 2 ? this.box.top() : this.box.bottom(),
						6, Paint.of(Palette.fade(Palette.WHITE, on)), Paint.of(Palette.fade(Palette.PURPLE, on)));
			}
		}
		if (light > 0.02f) {
			this.drawLabel(canvas, light);
		}
	}

	private void drawFailed(Canvas canvas) {
		canvas.card(this.box.left(), this.box.top(), this.box.width(), this.box.height(), 3, 0xCC2A2013, 0x66F5B841);
		canvas.icon(Icon.ALERT, this.box.left() + this.box.width() / 2, this.box.top() + this.box.height() / 2, 10, Palette.WARNING);
	}

	/** Its name and its size, above it or, at the top of the screen, below it. */
	private void drawLabel(Canvas canvas, float shown) {
		Component size = Component.literal(Math.round(this.item.spot().scale() * 100) + "%");
		float nameWidth = canvas.width(Type.SMALL, this.getMessage());
		float width = nameWidth + canvas.width(Type.SMALL, size) + 17;
		float screen = canvas.graphics().guiWidth();
		float x = Math.clamp(this.box.left() + (this.box.width() - width) / 2, 2, Math.max(2, screen - width - 2));
		float y = this.box.top() - LABEL - AWAY;
		if (y < 2) {
			y = this.box.bottom() + AWAY;
		}
		canvas.box(x, y, width, LABEL, 4, Palette.fade(0xF0110E18, shown));
		canvas.text(Type.SMALL, this.getMessage(), x + 6, y + LABEL / 2, Palette.fade(Palette.WHITE, shown));
		canvas.text(Type.SMALL, size, x + 11 + nameWidth, y + LABEL / 2, Palette.fade(Palette.PURPLE_LIGHT, shown));
	}

	@Override
	protected void handleCursor(GuiGraphicsExtractor graphics) {
		if (this.isHovered()) {
			boolean corner = this.isAtCorner(graphics.mouseX(), graphics.mouseY());
			graphics.requestCursor(corner ? CursorTypes.CROSSHAIR : CursorTypes.RESIZE_ALL);
		}
	}

	@Override
	protected void updateWidgetNarration(NarrationElementOutput output) {
		output.add(NarratedElementType.TITLE, Texts.of("hud.narration", this.getMessage(), Math.round(this.item.spot().scale() * 100)));
		output.add(NarratedElementType.USAGE, Texts.of("hud.narration.usage"));
	}
}
