package io.github.dpotentt.potentclient.features;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/** Short messages above the hotbar. Only the player sees them. */
public final class Say {
	private Say() {
	}

	public static void above(Component text) {
		Minecraft.getInstance().gui.hud.setOverlayMessage(text, false);
	}
}
