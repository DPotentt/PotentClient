package io.github.dpotentt.potentclient.ui.widget;

import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Motion;
import io.github.dpotentt.potentclient.ui.draw.Paint;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.draw.Type;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.OptionInstance.OptionInstanceSliderButton;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.util.Util;
import org.jspecify.annotations.Nullable;

/** A number that is dragged, or changed with the left and the right key. */
final class SliderRow extends GameRow<AbstractSliderButton> {
	/** Some values take effect a moment after the last key, because each change makes the game work. */
	private static final int WAIT = 600;

	private final Motion position;
	private @Nullable Component splitMessage;
	private Component value = Component.empty();
	private boolean dragging;
	private long applyAt;

	SliderRow(AbstractSliderButton slider, @Nullable OptionInstance<?> option, boolean follows) {
		super(name(slider.getMessage(), option), slider, follows);
		this.position = new Motion((float) slider.value, 0.03f);
	}

	/** A slider says "Name: value" about itself, and only here they are apart. */
	private static Component name(Component message, @Nullable OptionInstance<?> option) {
		if (option != null && hasText(option.caption)) {
			return option.caption;
		}
		if (message.getContents() instanceof TranslatableContents text && text.getArgs().length > 1
				&& text.getArgs()[0] instanceof Component name) {
			return name;
		}
		String all = message.getString();
		int end = colon(all);
		return end > 0 ? Component.literal(all.substring(0, end).stripTrailing()) : message;
	}

	/** Chinese and Japanese have a wider one. */
	private static int colon(String text) {
		return Math.max(text.indexOf(':'), text.indexOf('：'));
	}

	/** The game never shows the name of its chat delay alone, and has no text for it. */
	private static boolean hasText(Component name) {
		return !(name.getContents() instanceof TranslatableContents text) || Language.getInstance().has(text.getKey());
	}

	/** What it is set to, as the player reads it. */
	public Component value() {
		Component message = this.widget.getMessage();
		if (message != this.splitMessage) {
			this.splitMessage = message;
			String all = message.getString();
			String name = this.getMessage().getString();
			// The name in front of the value can be another one than the option's own: "Chunk Fade Time" says "Chunk Fade: None".
			String value = all.startsWith(name) ? all.substring(name.length()) : all.substring(colon(all) + 1);
			// Between them is a colon, in some languages with spaces around it.
			this.value = Component.literal(value.replaceFirst("^[\\s:：]+", ""));
		}
		return this.value;
	}

	private float trackWidth() {
		return Math.clamp(this.getWidth() * 0.27f, 70, 120);
	}

	private void follow(MouseButtonEvent event) {
		float left = this.getRight() - PADDING - this.trackWidth();
		this.widget.setValue((event.x() - left) / this.trackWidth());
	}

	private void apply() {
		this.applyAt = 0;
		if (this.widget instanceof OptionInstanceSliderButton<?> slider) {
			slider.applyUnsavedValue();
			slider.resetValue();
		}
	}

	@Override
	public void onClick(MouseButtonEvent event, boolean doubleClick) {
		if (event.x() >= this.getRight() - PADDING - this.trackWidth() - 6) {
			this.dragging = true;
			this.follow(event);
		}
	}

	@Override
	protected void onDrag(MouseButtonEvent event, double dx, double dy) {
		if (this.dragging) {
			this.follow(event);
		}
	}

	@Override
	public void onRelease(MouseButtonEvent event) {
		if (this.dragging) {
			this.dragging = false;
			this.widget.onRelease(event);
			this.apply();
		}
	}

	/** Not when the mouse goes down, but when it goes up again, like the game's own sliders. */
	@Override
	public void playDownSound(SoundManager sounds) {
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (!this.isActive() || !event.isLeft() && !event.isRight()) {
			return false;
		}
		this.widget.canChangeValue = true;
		this.widget.keyPressed(event);
		this.applyAt = Util.getMillis() + WAIT;
		return true;
	}

	@Override
	protected boolean isBusy() {
		return this.dragging || this.applyAt != 0;
	}

	@Override
	public void tick() {
		if (this.applyAt != 0 && Util.getMillis() >= this.applyAt) {
			this.apply();
		}
		super.tick();
	}

	@Override
	public void leave() {
		this.dragging = false;
		this.apply();
	}

	@Override
	protected float drawValue(Canvas canvas, float right, float middle, float lit) {
		float width = this.trackWidth();
		float left = right - width;
		float place = this.position.to(canvas, (float) this.widget.value);
		float strength = this.isActive() ? 1 : 0.4f;
		float knob = left + 4 + (width - 8) * place;
		canvas.box(left, middle - 1.5f, width, 3, 1.5f, Palette.fade(Palette.mix(0xFF2A2634, 0xFF3A3548, lit), strength));
		canvas.box(left, middle - 1.5f, knob - left, 3, 1.5f, Paint.BRAND.fade(strength));
		float size = 10 + 2 * Math.max(lit, this.dragging ? 1 : 0);
		canvas.hexagon(knob, middle, size, Paint.of(Palette.fade(Palette.WHITE, strength)), Paint.of(0));

		Component text = this.value();
		float room = this.getWidth() * 0.24f;
		float textWidth = Math.min(room, canvas.width(Type.BODY, text));
		float textX = left - 7 - textWidth;
		canvas.text(Type.BODY, canvas.fit(Type.BODY, text, room), textX, middle,
				this.isActive() ? Palette.mix(Palette.MUTED, Palette.TEXT, lit) : Palette.FAINT);
		return textX;
	}
}
