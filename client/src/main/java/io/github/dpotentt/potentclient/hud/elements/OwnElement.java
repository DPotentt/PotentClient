package io.github.dpotentt.potentclient.hud.elements;

import io.github.dpotentt.potentclient.feature.Option;
import io.github.dpotentt.potentclient.feature.Options;
import io.github.dpotentt.potentclient.hud.HudElement;
import io.github.dpotentt.potentclient.hud.Spot;
import io.github.dpotentt.potentclient.ui.Texts;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/** An element that Potent Client brings. Its name is among the texts as {@code element.<id>}. */
abstract class OwnElement implements HudElement {
	private final String id;
	private final Icon icon;
	private final Spot start;
	protected final Options options = new Options();
	protected final Minecraft game = Minecraft.getInstance();

	OwnElement(String id, Icon icon, Spot start) {
		this.id = id;
		this.icon = icon;
		this.start = start;
	}

	final String id() {
		return this.id;
	}

	@Override
	public final Component name() {
		return Texts.of("element." + this.id);
	}

	@Override
	public final Component explanation() {
		return Texts.of("element." + this.id + ".hint");
	}

	@Override
	public final Icon icon() {
		return this.icon;
	}

	@Override
	public final Spot start() {
		return this.start;
	}

	@Override
	public final List<Option<?>> options() {
		return this.options.all();
	}

	/** Called 20 times a second while there is a world and it is shown. */
	void tick() {
	}

	/** Whether there is a player to ask. In the editor, there may be none. */
	protected final boolean isPlaying() {
		return this.game.player != null && this.game.level != null;
	}
}
