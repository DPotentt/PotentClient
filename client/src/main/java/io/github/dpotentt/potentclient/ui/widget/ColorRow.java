package io.github.dpotentt.potentclient.ui.widget;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.dpotentt.potentclient.feature.Tint;
import io.github.dpotentt.potentclient.ui.Texts;
import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.draw.Motion;
import io.github.dpotentt.potentclient.ui.draw.Paint;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.draw.Type;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/** A colour. A click opens everything to choose another one below it: an area, two bars, a few good colours, and its digits can be typed. */
public final class ColorRow extends Row {
	private static final int[] GOOD = {0xFFFFFF, 0xA7A2B5, 0x0B0910, 0xC084FC, 0x7C3AED, 0x60A5FA, 0x22D3EE, 0x4ADE80, 0xFACC15, 0xFB923C, 0xF87171, 0xF472B6};
	private static final int AREA = 58;
	private static final int BAR = 11;
	private static final int GAP = 6;
	private static final int DOT = 11;
	private static final int OPEN = HEIGHT + 3 + AREA + GAP + DOT + 8;
	private static final float CHIP = 26;

	private enum Part {
		AREA, HUE, OPACITY
	}

	private final Supplier<Tint> now;
	private final Consumer<Tint> change;
	private final Motion opening = new Motion(0, 0.06f);
	private boolean open;
	private @Nullable Part dragged;
	/** Greys have no place in the rainbow of their own, so the last one stays. */
	private float hue;
	private float strength;
	private float brightness;
	private int understood;
	/** What has been typed of a new colour so far. */
	private String typed = "";

	/** @param now the colour, which can also change in other ways */
	public ColorRow(Component name, Supplier<Tint> now, Consumer<Tint> change) {
		super(name);
		this.now = now;
		this.change = change;
		this.understood = now.get().color() ^ 1;
		this.understand();
	}

	private void understand() {
		int color = this.now.get().color();
		if (color != this.understood) {
			this.understood = color;
			float[] parts = Tint.hsv(color);
			if (parts[1] > 0) {
				this.hue = parts[0];
			}
			if (parts[2] > 0) {
				this.strength = parts[1];
			}
			this.brightness = parts[2];
		}
	}

	private void choose(int color) {
		this.understood = color;
		this.change.accept(this.now.get().with(color));
	}

	private void chooseMixed() {
		this.choose(this.now.get().color() & 0xFF000000 | Tint.rgb(this.hue, this.strength, this.brightness));
	}

	private int areaLeft() {
		return this.getX() + PADDING;
	}

	private int areaTop() {
		return this.getY() + HEIGHT + 3;
	}

	private int hueLeft() {
		return this.getRight() - PADDING - 2 * BAR - GAP;
	}

	private int areaWidth() {
		return this.hueLeft() - GAP - this.areaLeft();
	}

	private int dotsTop() {
		return this.areaTop() + AREA + GAP;
	}

	/** The colours take as much room as there is, but aren't further apart than looks good. */
	private float dotStep() {
		return Math.min(DOT + 5, (this.rainbowLeft() - 6f - this.areaLeft()) / GOOD.length);
	}

	private float rainbowLeft() {
		return this.getRight() - PADDING - Canvas.measure(Type.SMALL, Texts.of("color.rainbow")) - 14;
	}

	@Override
	protected void press(InputWithModifiers input) {
		this.open = !this.open;
		this.typed = "";
		this.setHeight(this.open ? OPEN : HEIGHT);
	}

	@Override
	public void onClick(MouseButtonEvent event, boolean doubleClick) {
		double x = event.x();
		double y = event.y();
		if (y < this.getY() + HEIGHT) {
			this.press(event);
			return;
		}
		this.typed = "";
		if (y >= this.dotsTop() - 2) {
			if (x >= this.rainbowLeft() - 3) {
				this.change.accept(this.now.get().rainbow(!this.now.get().rainbow()));
				return;
			}
			int dot = (int) Math.floor((x - this.areaLeft()) / this.dotStep());
			if (dot >= 0 && dot < GOOD.length) {
				this.choose(this.now.get().color() & 0xFF000000 | GOOD[dot]);
				this.understood ^= 1;
				this.understand();
			}
			return;
		}
		this.dragged = x < this.hueLeft() - GAP / 2f ? Part.AREA : x < this.hueLeft() + BAR + GAP / 2f ? Part.HUE : Part.OPACITY;
		this.follow(x, y);
	}

	private void follow(double x, double y) {
		float across = (float) Math.clamp((x - this.areaLeft()) / this.areaWidth(), 0, 1);
		float down = (float) Math.clamp((y - this.areaTop()) / AREA, 0, 1);
		switch (this.dragged) {
			case AREA -> {
				this.strength = across;
				this.brightness = 1 - down;
				this.chooseMixed();
			}
			case HUE -> {
				this.hue = Math.min(down, 0.999f);
				this.chooseMixed();
			}
			case OPACITY -> this.choose(this.now.get().color() & 0xFFFFFF | Math.round((1 - down) * 255) << 24);
			case null -> {
			}
		}
	}

	@Override
	protected void onDrag(MouseButtonEvent event, double dx, double dy) {
		this.follow(event.x(), event.y());
	}

	@Override
	public void onRelease(MouseButtonEvent event) {
		this.dragged = null;
	}

	@Override
	public void leave() {
		this.dragged = null;
		this.typed = "";
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (!this.isActive()) {
			return false;
		}
		if (this.open && event.isCopy()) {
			Minecraft.getInstance().keyboardHandler.setClipboard("#" + this.now.get().digits());
			return true;
		}
		if (this.open && event.isPaste()) {
			this.take(Minecraft.getInstance().keyboardHandler.getClipboard().strip());
			return true;
		}
		if (this.open && event.key() == InputConstants.KEY_BACKSPACE && !this.typed.isEmpty()) {
			this.typed = this.typed.substring(0, this.typed.length() - 1);
			return true;
		}
		if (event.isLeft() || event.isRight()) {
			int at = -1;
			for (int i = 0; i < GOOD.length; i++) {
				at = GOOD[i] == (this.now.get().color() & 0xFFFFFF) ? i : at;
			}
			this.choose(this.now.get().color() & 0xFF000000 | GOOD[Math.floorMod(at + (event.isLeft() ? -1 : 1), GOOD.length)]);
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	public boolean charTyped(CharacterEvent event) {
		String letter = event.codepointAsString();
		if (!this.open || !this.isActive() || !letter.matches("[0-9a-fA-F#]")) {
			return false;
		}
		if (!letter.equals("#")) {
			this.typed += letter.toUpperCase(Locale.ROOT);
			if (this.typed.length() == 6) {
				this.take(this.typed);
			}
		}
		return true;
	}

	private void take(String digits) {
		this.typed = "";
		try {
			int color = Tint.parse(digits).color();
			// Without digits for it, the opacity stays.
			boolean whole = digits.replace("#", "").length() == 8;
			this.choose(whole ? color : this.now.get().color() & 0xFF000000 | color & 0xFFFFFF);
			this.understood ^= 1;
			this.understand();
		} catch (IllegalArgumentException e) {
			// It was something else that had been copied.
		}
	}

	@Override
	protected void draw(Canvas canvas, float lit) {
		this.understand();
		float opened = this.opening.to(canvas, this.open);
		float middle = this.getY() + HEIGHT / 2f;
		boolean overHead = lit > 0 && canvas.graphics().mouseY() < this.getY() + HEIGHT;
		if (overHead) {
			canvas.box(this.getX() + 2, this.getY() + 1.5f, this.getWidth() - 4, HEIGHT - 3, 4, Palette.fade(0x1FFFFFFF, lit));
		}
		float end = this.drawValue(canvas, this.getRight() - PADDING, middle, lit);
		this.drawName(canvas, Type.BODY, this.getX() + PADDING, end - 6, middle,
				this.isActive() ? Palette.mix(0xFFD9D5E4, Palette.WHITE, lit) : Palette.FAINT);
		if (this.open) {
			float before = canvas.fade(opened);
			this.drawChoices(canvas);
			canvas.opacity(before);
		}
	}

	@Override
	protected float drawValue(Canvas canvas, float right, float middle, float lit) {
		Tint tint = this.now.get();
		float strength = this.isActive() ? 1 : 0.4f;
		float before = canvas.fade(strength);
		float left = right - CHIP;
		checker(canvas, left, middle - 6, CHIP, 12);
		canvas.card(left, middle - 6, CHIP, 12, 4, tint.now(), Palette.mix(0x55FFFFFF, 0xAAFFFFFF, lit));
		Component digits = this.typed.isEmpty() ? tint.rainbow() ? Texts.of("color.rainbow") : Component.literal("#" + tint.digits())
				: Component.literal("#" + this.typed + "_");
		float width = canvas.width(Type.BODY, digits);
		canvas.text(Type.BODY, digits, left - 7 - width, middle, this.typed.isEmpty() ? Palette.mix(Palette.MUTED, Palette.TEXT, lit) : Palette.PURPLE_LIGHT);
		canvas.opacity(before);
		return left - 7 - width;
	}

	/** Shows through where a colour isn't opaque. */
	private static void checker(Canvas canvas, float x, float y, float width, float height) {
		canvas.box(x, y, width, height, 3, 0xFF3A3548);
		for (int column = 0; column * 4 < width - 1; column++) {
			for (int line = column % 2; line * 4 < height - 1; line += 2) {
				float left = x + column * 4;
				float top = y + line * 4;
				if (column > 0 || line > 0) {
					canvas.fill(left, top, Math.min(4, x + width - 1 - left), Math.min(4, y + height - 1 - top), 0xFF6F6A7D);
				}
			}
		}
	}

	private void drawChoices(Canvas canvas) {
		int left = this.areaLeft();
		int top = this.areaTop();
		int width = this.areaWidth();
		Tint tint = this.now.get();
		int full = 0xFF000000 | Tint.rgb(this.hue, 1, 1);
		canvas.fill(left, top, width, AREA, Paint.leftToRight(Palette.WHITE, full));
		canvas.fill(left, top, width, AREA, Paint.topToBottom(0x00000000, 0xFF000000));
		canvas.frame(left, top, width, AREA, 0, Palette.LINE_LIT);
		float x = left + width * this.strength;
		float y = top + AREA * (1 - this.brightness);
		canvas.hexagon(x, y, 9, Paint.of(tint.color() | 0xFF000000), Paint.of(this.brightness > 0.6f && this.strength < 0.5f ? Palette.BLACK : Palette.WHITE));

		int hueLeft = this.hueLeft();
		float piece = AREA / 6f;
		for (int i = 0; i < 6; i++) {
			canvas.fill(hueLeft, top + i * piece, BAR, piece + canvas.hairline(),
					Paint.topToBottom(0xFF000000 | Tint.rgb(i / 6f, 1, 1), 0xFF000000 | Tint.rgb((i + 1) / 6f, 1, 1)));
		}
		mark(canvas, hueLeft, top + AREA * this.hue);
		int opacityLeft = hueLeft + BAR + GAP;
		checker(canvas, opacityLeft, top, BAR, AREA);
		canvas.fill(opacityLeft, top, BAR, AREA, Paint.topToBottom(tint.color() | 0xFF000000, tint.color() & 0xFFFFFF));
		mark(canvas, opacityLeft, top + AREA * (1 - (tint.color() >>> 24) / 255f));

		float middle = this.dotsTop() + DOT / 2f;
		float step = this.dotStep();
		for (int i = 0; i < GOOD.length; i++) {
			boolean chosen = (tint.color() & 0xFFFFFF) == GOOD[i];
			canvas.hexagon(left + i * step + DOT / 2f, middle, chosen ? DOT + 2 : DOT, Paint.of(0xFF000000 | GOOD[i]),
					Paint.of(chosen ? Palette.WHITE : 0x40FFFFFF));
		}
		float rainbow = this.rainbowLeft();
		canvas.hexagon(rainbow + 5, middle, 9, Paint.of(tint.rainbow() ? Palette.PURPLE : 0xFF2A2634), Paint.of(Palette.LINE_LIT));
		if (tint.rainbow()) {
			canvas.icon(Icon.CHECK, rainbow + 5, middle, 6, Palette.WHITE);
		}
		canvas.text(Type.SMALL, Texts.of("color.rainbow"), rainbow + 13, middle, tint.rainbow() ? Palette.TEXT : Palette.MUTED);
	}

	private static void mark(Canvas canvas, float left, float y) {
		canvas.box(left - 1.5f, y - 1.5f, BAR + 3, 3, 1.5f, Palette.WHITE);
	}

	@Override
	protected void updateWidgetNarration(NarrationElementOutput output) {
		output.add(NarratedElementType.TITLE, CommonComponents.optionNameValue(this.getMessage(), Component.literal(this.now.get().digits())));
		output.add(NarratedElementType.USAGE, Texts.of("color.usage"));
	}
}
