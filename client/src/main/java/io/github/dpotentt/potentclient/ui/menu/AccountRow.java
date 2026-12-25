package io.github.dpotentt.potentclient.ui.menu;

import io.github.dpotentt.potentclient.ui.Texts;
import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.draw.Type;
import io.github.dpotentt.potentclient.ui.widget.Row;
import java.util.function.Supplier;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.PlayerSkin;

/** One account in the list below the {@link AccountChip}. */
final class AccountRow extends Row {
	private static final int HEAD = 12;
	private static final int BEFORE_NAME = PADDING + HEAD + 6;

	enum State {
		/** Pressing it switches to it. */
		OTHER,
		/** It plays at the moment. */
		ACTIVE,
		/** It plays in a moment. */
		NEXT,
		SIGN_IN_AGAIN;

		private Component words() {
			return switch (this) {
				case OTHER, ACTIVE -> CommonComponents.EMPTY;
				case NEXT -> Texts.of("accounts.switching");
				case SIGN_IN_AGAIN -> Texts.of("accounts.sign_in_again");
			};
		}
	}

	private final Component name;
	private final Supplier<PlayerSkin> skin;
	private final State state;
	private final Runnable action;

	/** @param usable whether it can be pressed at the moment */
	AccountRow(String name, Supplier<PlayerSkin> skin, State state, boolean usable, Runnable action) {
		super(state == State.ACTIVE ? Texts.of("accounts.current", name) : Component.literal(name), 22);
		this.name = Component.literal(name);
		this.skin = skin;
		this.state = state;
		this.action = action;
		this.active = usable;
	}

	State state() {
		return this.state;
	}

	@Override
	protected void press(InputWithModifiers input) {
		this.action.run();
	}

	@Override
	protected void draw(Canvas canvas, float lit) {
		float middle = this.getY() + this.getHeight() / 2f;
		this.drawLight(canvas, lit);
		boolean plays = this.state == State.ACTIVE || this.state == State.NEXT;
		float before = canvas.fade(this.isActive() || plays ? 1 : 0.5f);
		canvas.face(this.skin.get(), this.getX() + PADDING, middle - HEAD / 2f, HEAD);
		float end = this.drawValue(canvas, this.getRight() - PADDING, middle, lit);
		float x = this.getX() + BEFORE_NAME;
		canvas.text(Type.STRONG, canvas.fit(Type.STRONG, this.name, end - 6 - x), x, middle, plays ? Palette.WHITE : Palette.TEXT);
		canvas.opacity(before);
	}

	@Override
	protected float drawValue(Canvas canvas, float right, float middle, float lit) {
		if (this.state == State.ACTIVE) {
			canvas.icon(Icon.CHECK, right - 5, middle, 10, Palette.PURPLE_LIGHT);
			return right - 12;
		}
		Component words = this.state.words();
		canvas.textRight(Type.SMALL, words, right, middle, this.state == State.SIGN_IN_AGAIN ? Palette.WARNING : Palette.MUTED);
		return right - canvas.width(Type.SMALL, words);
	}
}
