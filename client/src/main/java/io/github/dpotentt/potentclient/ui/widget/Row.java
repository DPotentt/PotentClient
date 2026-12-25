package io.github.dpotentt.potentclient.ui.widget;

import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.draw.Type;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/** One line of a list: a name on the left, and something to use or to read on the right. */
public abstract class Row extends Control {
	public static final int HEIGHT = 20;
	protected static final int PADDING = 9;

	private boolean shortened;
	private @Nullable BooleanSupplier needed;

	protected Row(Component name) {
		this(name, HEIGHT);
	}

	protected Row(Component name, int height) {
		super(0, 0, 0, height, name);
	}

	/** Something else may have to be switched on before this does anything. */
	public final void usableIf(BooleanSupplier needed) {
		this.needed = needed;
	}

	@Override
	public boolean isActive() {
		return super.isActive() && (this.needed == null || this.needed.getAsBoolean());
	}

	/**
	 * Draws the right side.
	 *
	 * @param right where it ends
	 * @return where it begins, because the name can go up to there
	 */
	protected abstract float drawValue(Canvas canvas, float right, float middle, float lit);

	@Override
	protected void draw(Canvas canvas, float lit) {
		float middle = this.getY() + this.getHeight() / 2f;
		this.drawLight(canvas, lit);
		float end = this.drawValue(canvas, this.getRight() - PADDING, middle, lit);
		int color = this.isActive() ? Palette.mix(0xFFD9D5E4, Palette.WHITE, lit) : Palette.FAINT;
		this.drawName(canvas, Type.BODY, this.getX() + PADDING, end - 6, middle, color);
	}

	/** Draws the name as far as there is room for it. */
	protected final void drawName(Canvas canvas, Type type, float x, float end, float middle, int color) {
		this.shortened = canvas.width(type, this.getMessage()) > end - x;
		canvas.text(type, canvas.fit(type, this.getMessage(), end - x), x, middle, color);
	}

	protected final void drawLight(Canvas canvas, float lit) {
		if (lit > 0) {
			canvas.box(this.getX() + 2, this.getY() + 1.5f, this.getWidth() - 4, this.getHeight() - 3, 4,
					Palette.fade(0x1FFFFFFF, lit));
		}
	}

	/** A name that didn't fit is part of the hint. */
	@Override
	public @Nullable Component hint() {
		Component hint = this.explanation();
		if (!this.shortened) {
			return hint;
		}
		return hint == null ? this.getMessage() : CommonComponents.joinLines(this.getMessage(), hint);
	}

	protected @Nullable Component explanation() {
		return super.hint();
	}

	/** Whether it isn't on a common background with those above and below it. */
	public boolean standsAlone() {
		return false;
	}

	/** Called before everything is placed, for rows whose height depends on how wide the list is. */
	protected void fitTo(Canvas canvas, int width) {
	}

	/** Called 20 times a second while it is on the screen. */
	public void tick() {
	}

	/** Called when it won't be used any more, or not for now. */
	public void leave() {
	}

	/** @return 2 if all the words are in the name, 1 if they are in the explanation as well, 0 if not */
	public int matches(String[] words) {
		String name = this.getMessage().getString().toLowerCase(Locale.ROOT);
		Component explanation = this.explanation();
		String all = explanation == null ? name : name + "\n" + explanation.getString().toLowerCase(Locale.ROOT);
		boolean inName = true;
		for (String word : words) {
			if (!all.contains(word)) {
				return 0;
			}
			inName &= name.contains(word);
		}
		return inName ? 2 : 1;
	}

	void stopHovering() {
		this.isHovered = false;
	}
}
