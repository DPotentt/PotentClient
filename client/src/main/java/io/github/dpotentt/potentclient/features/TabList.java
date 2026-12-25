package io.github.dpotentt.potentclient.features;

import io.github.dpotentt.potentclient.feature.Feature;
import io.github.dpotentt.potentclient.feature.Option;
import io.github.dpotentt.potentclient.hud.elements.Ping;
import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.GameText;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/** The list of players shows how good their connections are as a number. */
public final class TabList extends Feature {
	private final Option.Switch colored = this.options.onOff("colored", true);
	private final Option.Color color = this.options.color("text_color", Palette.WHITE);

	public TabList() {
		super("tab_list", Group.SCREEN, Icon.USERS, true);
	}

	/** How much more room a number needs than the picture that the game shows. */
	public static final int WIDER = 8;

	public void drawPing(GuiGraphicsExtractor graphics, int right, int y, int ping) {
		Canvas canvas = Canvas.of(graphics);
		Component text = Component.literal(ping < 0 ? "?" : ping > 999 ? "999" : Integer.toString(ping));
		GameText.right(canvas, text, right - 1, y + 3.5f, ping >= 0 && this.colored.on() ? Ping.color(ping) : this.color.now(), true);
	}
}
