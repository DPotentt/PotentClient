package io.github.dpotentt.potentclient.hud;

import io.github.dpotentt.potentclient.feature.Option;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import java.util.List;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/**
 * Something that is shown over the game while playing. The player can move it, resize it, hide it and change its
 * options in the HUD editor, without anything to do for the element. {@link PotentHud#register} adds it.
 */
public interface HudElement {
	/** What the player knows it as. */
	Component name();

	/** What it is good for, or nothing. */
	default @Nullable Component explanation() {
		return null;
	}

	/** What stands for it among the other elements. */
	default Icon icon() {
		return Icon.LAYOUT;
	}

	/** Where it is until the player moves it. */
	Spot start();

	/** What the player can set for it. The element keeps the options, and asks them for their values when it draws. */
	default List<Option<?>> options() {
		return List.of();
	}

	/** Called for every picture before {@link #draw}, so the size can follow what there is to show. */
	HudSize size(HudFrame frame);

	/** Draws it from 0, 0 to its size. The right place and the right scale are already set. */
	void draw(HudFrame frame);
}
