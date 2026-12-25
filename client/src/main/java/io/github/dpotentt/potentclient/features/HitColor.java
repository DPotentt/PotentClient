package io.github.dpotentt.potentclient.features;

import io.github.dpotentt.potentclient.feature.Feature;
import io.github.dpotentt.potentclient.feature.Option;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import org.jspecify.annotations.Nullable;

/** The colour that somebody has for a moment after they were hit. */
public final class HitColor extends Feature {
	/** The game's own small picture with the colours (see OverlayTextureMixin). */
	public interface Texture {
		/** @param color of the half for hits, as the game has it: its opacity is how much is left of what is below */
		void potentClient$paint(int color);
	}

	private static final int OF_THE_GAME = 0xB2FF0000;

	private final Option.Color color = this.options.color("color", 0x80A855F7);

	public HitColor() {
		super("hit_color", Group.WORLD, Icon.SWORD, false);
	}

	public int forTheGame() {
		if (!this.isOn()) {
			return OF_THE_GAME;
		}
		int color = this.color.get().color();
		return 255 - (color >>> 24) << 24 | color & 0xFFFFFF;
	}

	@Override
	public void changed() {
		Minecraft game = Minecraft.getInstance();
		@Nullable GameRenderer renderer = game == null ? null : game.gameRenderer;
		// Before that, the picture is made with the right colour in the first place.
		if (renderer != null) {
			((Texture) renderer.overlayTexture()).potentClient$paint(this.forTheGame());
		}
	}
}
