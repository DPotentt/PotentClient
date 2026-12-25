package io.github.dpotentt.potentclient.ui;

import io.github.dpotentt.potentclient.PotentClient;
import io.github.dpotentt.potentclient.link.LauncherLink;
import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Paint;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.draw.Type;
import io.github.dpotentt.potentclient.ui.hub.Hub;
import io.github.dpotentt.potentclient.ui.menu.MainMenu;
import io.github.dpotentt.potentclient.ui.widget.Control;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.network.chat.Component;

/** The way into Potent Client from the game's own title screen and pause menu, for players who keep those. */
public final class MenuButton extends Control {
	private static final Component NAME = Texts.of("name");
	private static final int EDGE = 6;
	private static final int HEIGHT = 20;
	/** From the left edge of the button to its name. */
	private static final int TEXT = 22;
	/** The game draws the title of the music that is playing in the same corner of the pause menu. */
	private static final int MUSIC_HEIGHT = 30;

	private final Screen screen;

	private MenuButton(Screen screen, int y) {
		super(EDGE, y, (int) Math.ceil(Canvas.measure(Type.STRONG, NAME)) + TEXT + 8, HEIGHT, NAME);
		this.screen = screen;
	}

	@Override
	public Component hint() {
		return Texts.of("open");
	}

	/** Adds the button if the screen is one that has it. */
	public static void addTo(Screen screen, Consumer<AbstractWidget> add) {
		if (screen instanceof MainMenu) {
			return;
		}
		if (screen instanceof TitleScreen) {
			add.accept(new MenuButton(screen, EDGE));
		} else if (screen instanceof PauseScreen pause && pause.showsPauseMenu()) {
			add.accept(new MenuButton(screen, pause.rendersNowPlayingToast() ? MUSIC_HEIGHT + EDGE : EDGE));
		}
	}

	@Override
	protected void press(InputWithModifiers input) {
		Minecraft.getInstance().gui.setScreen(new Hub(this.screen, Hub.lastPlace()));
	}

	@Override
	protected void draw(Canvas canvas, float lit) {
		float middle = this.getY() + HEIGHT / 2f;
		canvas.card(this.getX(), this.getY(), this.getWidth(), HEIGHT, 5, Palette.mix(0xB308070C, 0xE618151F, lit),
				Palette.mix(Palette.LINE_LIT, Palette.PURPLE, lit));
		canvas.logo(this.getX() + 11, middle, 16);
		canvas.text(Type.STRONG, NAME, this.getX() + TEXT, middle, Palette.TEXT);
		LauncherLink.State state = PotentClient.link().state();
		if (state == LauncherLink.State.OTHER_VERSION || state == LauncherLink.State.UNREADABLE) {
			canvas.hexagon(this.getRight() - 2, this.getY() + 2, 6, Paint.of(Palette.WARNING), Paint.of(0));
		}
	}
}
