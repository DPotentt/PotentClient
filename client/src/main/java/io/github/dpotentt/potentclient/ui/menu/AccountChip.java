package io.github.dpotentt.potentclient.ui.menu;

import io.github.dpotentt.potentclient.ui.Texts;
import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.draw.Type;
import io.github.dpotentt.potentclient.ui.widget.Control;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.PlayerSkin;

/** Who plays, at the top left of the main menu. It opens the list of accounts. */
final class AccountChip extends Control {
	static final int HEIGHT = 22;
	private static final int HEAD = 12;
	private static final int BEFORE_NAME = 5 + HEAD + 6;
	private static final int AFTER_NAME = 20;
	private static final Component SWITCHING = Texts.of("accounts.switching");

	private final Component name;
	private final Supplier<PlayerSkin> skin;
	private final BooleanSupplier switching;
	private final Runnable action;
	private boolean open;
	private int widest;

	/** @param switching whether another account will play in a moment */
	AccountChip(String name, Supplier<PlayerSkin> skin, BooleanSupplier switching, Runnable action) {
		super(0, 0, 0, HEIGHT, Texts.of("accounts.current", name));
		this.name = Component.literal(name);
		this.skin = skin;
		this.switching = switching;
		this.action = action;
	}

	/** @param widest how much room there is */
	void place(int x, int y, int widest) {
		this.widest = widest;
		this.place(x, y, this.wantedWidth(), HEIGHT);
	}

	private int wantedWidth() {
		return Math.min(this.widest, BEFORE_NAME + (int) Math.ceil(Canvas.measure(Type.STRONG, this.words())) + AFTER_NAME);
	}

	private Component words() {
		return this.switching.getAsBoolean() ? SWITCHING : this.name;
	}

	/** @param open whether the list is open below it */
	void mark(boolean open) {
		this.open = open;
	}

	@Override
	protected void press(InputWithModifiers input) {
		this.action.run();
	}

	@Override
	protected void draw(Canvas canvas, float lit) {
		this.setWidth(this.wantedWidth());
		float light = this.open ? 1 : lit;
		float x = this.getX();
		float y = this.getY();
		float middle = y + HEIGHT / 2f;
		canvas.card(x, y, this.getWidth(), HEIGHT, 6, Palette.mix(0xC40B0910, 0xE6221E2C, light),
				Palette.mix(Palette.LINE_LIT, Palette.PURPLE_LIGHT, light));
		canvas.face(this.skin.get(), x + 5, middle - HEAD / 2f, HEAD);
		float room = this.getWidth() - BEFORE_NAME - AFTER_NAME + 2;
		Component words = this.words();
		canvas.text(Type.STRONG, canvas.fit(Type.STRONG, words, room), x + BEFORE_NAME, middle,
				words == SWITCHING ? Palette.MUTED : Palette.WHITE);
		canvas.icon(Icon.CHEVRON, this.getRight() - 10, middle, 9, Palette.mix(Palette.MUTED, Palette.WHITE, light));
	}
}
