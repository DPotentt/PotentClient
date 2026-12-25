package io.github.dpotentt.potentclient.ui.menu;

import io.github.dpotentt.potentclient.game.DiscordAccount;
import io.github.dpotentt.potentclient.ui.Texts;
import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.draw.Type;
import io.github.dpotentt.potentclient.ui.widget.Control;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.network.chat.Component;

/** Connects the player's account on Discord, at the top right of the main menu. Once that is done, it isn't there any more. */
final class DiscordChip extends Control {
	private static final int BEFORE_WORDS = 24;
	private static final int AFTER_WORDS = 8;

	private final DiscordAccount account = DiscordAccount.get();
	private final int right;
	private final int widest;

	/** @param widest how much room there is */
	DiscordChip(int right, int y, int widest) {
		super(0, 0, 0, AccountChip.HEIGHT, Texts.of("discord.link"));
		this.right = right;
		this.widest = widest;
		this.place(right, y, 0, AccountChip.HEIGHT);
		this.follow();
	}

	/** Look the way things are. */
	void follow() {
		Component problem = this.account.problem();
		boolean waiting = this.account.state() == DiscordAccount.State.WAITING;
		this.setMessage(problem != null ? problem : waiting ? Texts.of("discord.waiting") : Texts.of("discord.link"));
		int width = Math.min(this.widest, BEFORE_WORDS + (int) Math.ceil(Canvas.measure(Type.STRONG, this.getMessage())) + AFTER_WORDS);
		this.place(this.right - width, this.getY(), width, AccountChip.HEIGHT);
		this.visible = waiting || this.account.state() == DiscordAccount.State.FREE;
	}

	@Override
	protected void press(InputWithModifiers input) {
		this.account.connect();
	}

	@Override
	protected void draw(Canvas canvas, float lit) {
		float middle = this.getY() + this.getHeight() / 2f;
		canvas.card(this.getX(), this.getY(), this.getWidth(), this.getHeight(), 6, Palette.mix(0xC40B0910, 0xE6221E2C, lit),
				Palette.mix(Palette.LINE_LIT, Palette.PURPLE_LIGHT, lit));
		canvas.icon(Icon.DISCORD, this.getX() + 13, middle, 11, Palette.mix(Palette.PURPLE_LIGHT, Palette.WHITE, lit));
		float room = this.getWidth() - BEFORE_WORDS - AFTER_WORDS + 2;
		canvas.text(Type.STRONG, canvas.fit(Type.STRONG, this.getMessage(), room), this.getX() + BEFORE_WORDS, middle, Palette.WHITE);
	}
}
