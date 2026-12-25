package io.github.dpotentt.potentclient.hud.elements;

import io.github.dpotentt.potentclient.feature.Option;
import io.github.dpotentt.potentclient.hud.Anchor;
import io.github.dpotentt.potentclient.hud.Spot;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;

/** How long the way to the server and back takes. */
public final class Ping extends TextElement {
	private final Option.Switch colored = this.options.onOff("colored", true);

	Ping() {
		super("ping", Icon.SIGNAL, Spot.at(Anchor.TOP_LEFT, 4, 120).shown(false), 500);
		this.withLook(true);
	}

	@Override
	protected void write(boolean example) {
		int ping = 42;
		if (!example) {
			PlayerInfo info = this.game.player.connection.getPlayerInfo(this.game.player.getUUID());
			ping = info == null ? 0 : info.getLatency();
		}
		this.line("ping", Component.literal(ping + " ms"), this.colored.on() ? color(ping) : 0);
	}

	/** Up to 50 ms can't be noticed, and 300 are a lot. */
	public static int color(int ping) {
		return Colors.of(1 - (ping - 50) / 250f);
	}
}
