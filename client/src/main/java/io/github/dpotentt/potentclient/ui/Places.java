package io.github.dpotentt.potentclient.ui;

import java.net.URI;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;

/** Where Potent Client is besides the game. */
public enum Places {
	/** Our own page knows where the server is at the moment, so an old mod still finds it. */
	DISCORD("https://potentclient.com/discord"),
	YOUTUBE("https://www.youtube.com/@PotentClient");

	private final URI address;

	Places(String address) {
		this.address = URI.create(address);
	}

	/** The game asks first, and comes back to the screen. */
	public void open(Screen from) {
		ConfirmLinkScreen.confirmLinkNow(from, this.address, true);
	}
}
