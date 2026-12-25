package io.github.dpotentt.potentclient.ui.widget;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Motion;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.draw.Type;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.StringUtil;
import net.minecraft.util.Util;

/** A short text that can be typed, once the row has been pressed. */
public final class NameRow extends Row {
	private static final float WIDTH = 120;

	private final Supplier<String> now;
	private final Consumer<String> change;
	private int longest = 32;
	private Predicate<String> allowed = text -> true;
	private Supplier<String> instead = () -> "";
	private final Motion light = new Motion(0, 0.05f);

	public NameRow(Component name, Supplier<String> now, Consumer<String> change) {
		super(name);
		this.now = now;
		this.change = change;
	}

	/** @param longest how many letters there can be */
	public NameRow upTo(int longest) {
		this.longest = longest;
		return this;
	}

	/** @param allowed whether the whole text can be like that, also while it is being typed */
	public NameRow onlyIf(Predicate<String> allowed) {
		this.allowed = allowed;
		return this;
	}

	/** @param instead what it will be if nothing is typed */
	public NameRow orElse(Supplier<String> instead) {
		this.instead = instead;
		return this;
	}

	/** Letters that are typed belong to it, also those that open or close something elsewhere. */
	//? if >=26.3
	@Override
	//? end
	public boolean capturesInput() {
		return this.isFocused();
	}

	@Override
	protected void press(InputWithModifiers input) {
		// A press moves the keyboard here, and that is all it needs.
	}

	private void add(String text) {
		String all = this.now.get() + StringUtil.filterText(text);
		if (all.codePointCount(0, all.length()) > this.longest) {
			all = all.substring(0, all.offsetByCodePoints(0, this.longest));
		}
		if (this.allowed.test(all)) {
			this.change.accept(all);
		}
	}

	@Override
	public boolean charTyped(CharacterEvent event) {
		if (!this.isFocused() || !event.isAllowedChatCharacter()) {
			return false;
		}
		this.add(event.codepointAsString());
		return true;
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		String text = this.now.get();
		if (event.isPaste()) {
			this.add(Minecraft.getInstance().keyboardHandler.getClipboard());
			return true;
		}
		if (event.key() == InputConstants.KEY_BACKSPACE) {
			if (!text.isEmpty()) {
				this.change.accept(event.hasControlDownWithQuirk() ? "" : text.substring(0, text.offsetByCodePoints(text.length(), -1)));
			}
			return true;
		}
		// The space bar would press the row otherwise.
		return event.key() == InputConstants.KEY_SPACE;
	}

	@Override
	protected float drawValue(Canvas canvas, float right, float middle, float lit) {
		float typing = this.light.to(canvas, this.isFocused());
		float width = Math.min(WIDTH, this.getWidth() * 0.55f);
		float left = right - width;
		canvas.card(left, middle - 7, width, 14, 4, Palette.mix(0x66221E2C, 0xCC2C2738, Math.max(lit, typing)),
				Palette.mix(Palette.LINE, Palette.PURPLE_LIGHT, typing));
		Component text = Component.literal(this.now.get());
		if (this.now.get().isEmpty()) {
			canvas.text(Type.BODY, canvas.fit(Type.BODY, Component.literal(this.instead.get()), width - 12), left + 5, middle, Palette.FAINT);
		}
		canvas.text(Type.BODY, canvas.fit(Type.BODY, text, width - 12), left + 5, middle, Palette.TEXT);
		if (this.isFocused() && Util.getMillis() / 500 % 2 == 0) {
			canvas.fill(left + 5.5f + Math.min(width - 12, canvas.width(Type.BODY, text)), middle - 4, 0.75f, 8, Palette.PURPLE_LIGHT);
		}
		return left;
	}
}
