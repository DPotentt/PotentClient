package io.github.dpotentt.potentclient.features;

import io.github.dpotentt.potentclient.feature.Feature;
import io.github.dpotentt.potentclient.feature.Option;
import io.github.dpotentt.potentclient.feature.Options;
import io.github.dpotentt.potentclient.ui.draw.Icon;

/** The lines around the block that the player looks at. */
public final class BlockOutline extends Feature {
	private final Option.Color color = this.options.color("color", 0xFFC084FC);
	private final Option.Range thickness = this.options.number("outline_thickness", 2, 0.5f, 6, 0.5f, Options::times);

	public BlockOutline() {
		super("block_outline", Group.WORLD, Icon.CUBE, false);
	}

	public int color() {
		return this.color.now();
	}

	/** @param width that the game would take */
	public float width(float width) {
		return width * this.thickness.get();
	}
}
