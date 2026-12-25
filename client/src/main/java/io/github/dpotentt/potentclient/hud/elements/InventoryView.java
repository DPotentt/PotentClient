package io.github.dpotentt.potentclient.hud.elements;

import io.github.dpotentt.potentclient.feature.Option;
import io.github.dpotentt.potentclient.hud.Anchor;
import io.github.dpotentt.potentclient.hud.Backgrounds;
import io.github.dpotentt.potentclient.hud.HudFrame;
import io.github.dpotentt.potentclient.hud.HudSize;
import io.github.dpotentt.potentclient.hud.Spot;
import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import net.minecraft.world.item.ItemStack;

/** The three lines of the inventory that otherwise can only be seen when it is open. */
final class InventoryView extends OwnElement {
	private static final int CELL = 18;
	private static final int EDGE = 4;

	private final Option.Switch behind = this.options.onOff("background", true);
	private final Option.Color background = this.options.color("background_color", 0x990B0910);
	private final Option.Choice<Backgrounds.Corners> corners = this.options.choice("corners", Backgrounds.Corners.SAME);
	private final Option.Color cells = this.options.color("cell_color", 0x1FFFFFFF);
	private final Option.Switch empty = this.options.onOff("hide_empty", false);

	InventoryView() {
		super("inventory", Icon.BAG, Spot.at(Anchor.BOTTOM_LEFT, 4, -4).shown(false));
	}

	private ItemStack item(int slot) {
		// The first nine are the hotbar.
		return this.isPlaying() ? this.game.player.getInventory().getItem(9 + slot) : ItemStack.EMPTY;
	}

	@Override
	public HudSize size(HudFrame frame) {
		if (this.empty.on() && !frame.editing()) {
			boolean something = false;
			for (int i = 0; i < 27; i++) {
				something |= !this.item(i).isEmpty();
			}
			if (!something) {
				return HudSize.NOTHING;
			}
		}
		return new HudSize(9 * CELL + 2 * EDGE - 1, 3 * CELL + 2 * EDGE - 1);
	}

	@Override
	public void draw(HudFrame frame) {
		Canvas canvas = frame.canvas();
		if (this.behind.on()) {
			Backgrounds.draw(canvas, 0, 0, 9 * CELL + 2 * EDGE - 1, 3 * CELL + 2 * EDGE - 1, 6, this.corners.get(), this.background.now());
		}
		for (int i = 0; i < 27; i++) {
			int x = EDGE + i % 9 * CELL;
			int y = EDGE + i / 9 * CELL;
			if (this.behind.on()) {
				Backgrounds.draw(canvas, x, y, CELL - 1, CELL - 1, 3, this.corners.get(), this.cells.now());
			}
			ItemStack item = this.isPlaying() ? this.item(i) : null;
			if (item != null && !item.isEmpty()) {
				canvas.move(x + 0.5f, y + 0.5f);
				canvas.graphics().item(item, 0, 0);
				canvas.graphics().itemDecorations(this.game.font, item, 0, 0);
				canvas.moveBack();
			}
		}
	}
}
