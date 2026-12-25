package io.github.dpotentt.potentclient.ui.widget;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.dpotentt.potentclient.ui.Texts;
import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.draw.Motion;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.draw.Type;
import java.util.Locale;
import java.util.function.Consumer;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/** What a key does, and which key that is. After it is pressed, it takes the next key as the new one. */
public final class KeyRow extends Row {
	private static final float THICK = 14;
	private static final int RESET_ROOM = 16;

	private final KeyMapping key;
	private final Consumer<KeyRow> listen;
	private final Consumer<KeyRow> reset;
	private final Motion waiting = new Motion(0, 0.05f);
	private boolean isListening;
	private @Nullable Component others;

	/**
	 * @param listen is called when this row wants to have the next key
	 * @param reset  is called when the key should be the one that it was at first
	 */
	public KeyRow(KeyMapping key, Consumer<KeyRow> listen, Consumer<KeyRow> reset) {
		super(Component.translatable(key.getName()));
		this.key = key;
		this.listen = listen;
		this.reset = reset;
	}

	public KeyMapping key() {
		return this.key;
	}

	public void listen(boolean on) {
		this.isListening = on;
	}

	/** Looks for other uses of the same key. As in the game, that is fine as long as both are the defaults. */
	public void compare(KeyMapping[] all) {
		this.others = null;
		if (this.key.isUnbound()) {
			return;
		}
		for (KeyMapping other : all) {
			if (other != this.key && this.key.same(other) && (!other.isDefault() || !this.key.isDefault())) {
				Component name = Component.translatable(other.getName());
				this.others = this.others == null ? name : Component.empty().append(this.others).append(", ").append(name);
			}
		}
	}

	public boolean isShared() {
		return this.others != null;
	}

	/** While it waits for a key, that key must not do what it does otherwise. */
	//? if >=26.3
	@Override
	//? end
	public boolean capturesInput() {
		return this.isListening;
	}

	private float capLeft() {
		return this.getRight() - PADDING - ChoiceRow.room(this);
	}

	private boolean isOverReset(double x) {
		return !this.key.isDefault() && x >= this.capLeft() - RESET_ROOM - 2 && x < this.capLeft() - 1;
	}

	@Override
	protected void press(InputWithModifiers input) {
		this.listen.accept(this);
	}

	@Override
	public void onClick(MouseButtonEvent event, boolean doubleClick) {
		if (this.isOverReset(event.x())) {
			this.reset.accept(this);
		} else {
			this.press(event);
		}
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		boolean deletes = event.key() == InputConstants.KEY_DELETE || event.key() == InputConstants.KEY_BACKSPACE;
		if (this.isActive() && deletes && !this.key.isDefault()) {
			this.reset.accept(this);
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	protected @Nullable Component explanation() {
		if (this.isListening) {
			return Texts.of("keys.escape");
		}
		Component shared = this.others == null ? null : Component.translatable("controls.keybinds.duplicateKeybinds", this.others);
		if (this.key.isDefault()) {
			return shared;
		}
		Component before = Texts.of("keys.default", this.key.getDefaultKey().getDisplayName());
		return shared == null ? before : CommonComponents.joinLines(shared, before);
	}

	@Override
	protected float drawValue(Canvas canvas, float right, float middle, float lit) {
		float wait = this.waiting.to(canvas, this.isListening);
		float left = this.capLeft();
		float width = right - left;
		float top = middle - THICK / 2;
		int line = this.isShared() ? Palette.fade(Palette.WARNING, 0.55f) : Palette.mix(Palette.LINE, Palette.LINE_LIT, lit);
		canvas.card(left, top, width, THICK, 4, Palette.mix(Palette.mix(0x66221E2C, 0xCC2C2738, lit), 0xFF2A1B3D, wait),
				Palette.mix(line, Palette.PURPLE_LIGHT, wait));
		Component text = this.isListening ? Texts.of("keys.press") : this.key.getTranslatedKeyMessage();
		float textWidth = Math.min(width - 10, canvas.width(Type.BODY, text));
		int color = this.isListening ? Palette.PURPLE_LIGHT
				: this.isShared() ? Palette.WARNING
				: this.key.isUnbound() ? Palette.FAINT
				: Palette.TEXT;
		canvas.text(Type.BODY, canvas.fit(Type.BODY, text, width - 10), left + (width - textWidth) / 2, middle, color);
		if (this.key.isDefault()) {
			return left;
		}
		boolean over = lit > 0 && this.isOverReset(canvas.graphics().mouseX());
		canvas.icon(Icon.UNDO, left - RESET_ROOM / 2f - 1, middle, 9, over ? Palette.PURPLE_LIGHT : Palette.MUTED);
		return left - RESET_ROOM;
	}

	/** A key can also be found by its own name. */
	@Override
	public int matches(String[] words) {
		String name = this.getMessage().getString().toLowerCase(Locale.ROOT);
		String all = name + "\n" + this.key.getTranslatedKeyMessage().getString().toLowerCase(Locale.ROOT);
		boolean inName = true;
		for (String word : words) {
			if (!all.contains(word)) {
				return 0;
			}
			inName &= name.contains(word);
		}
		return inName ? 2 : 1;
	}

	@Override
	protected void updateWidgetNarration(NarrationElementOutput output) {
		if (this.isListening) {
			output.add(NarratedElementType.TITLE, Texts.of("keys.press"));
			return;
		}
		output.add(NarratedElementType.TITLE, this.key.isUnbound()
				? Component.translatable("narrator.controls.unbound", this.getMessage())
				: Component.translatable("narrator.controls.bound", this.getMessage(), this.key.getTranslatedKeyMessage()));
		output.add(NarratedElementType.USAGE, Component.translatable("narration.button.usage.focused"));
	}
}
