package io.github.dpotentt.potentclient.hud.elements;

import io.github.dpotentt.potentclient.feature.Option;
import io.github.dpotentt.potentclient.hud.Anchor;
import io.github.dpotentt.potentclient.hud.HudFrame;
import io.github.dpotentt.potentclient.hud.HudSize;
import io.github.dpotentt.potentclient.hud.Spot;
import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** How many of the important things there are in the whole inventory. */
final class ItemCounter extends OwnElement {
	private static final int ITEM = 16;
	private static final float EDGE = 3;

	private record Counted(ItemStack item, int count) {
	}

	private final Option.Choice<Armor.Layout> layout = this.options.choice("layout", Armor.Layout.LEVEL);
	private final Option.Switch held = this.options.onOff("count_held", true);
	private final Option.Switch totems = this.options.onOff("count_totems", true);
	private final Option.Switch arrows = this.options.onOff("count_arrows", true);
	private final Option.Switch apples = this.options.onOff("count_golden_apples", true);
	private final Option.Switch pearls = this.options.onOff("count_ender_pearls", true);
	private final Option.Switch rockets = this.options.onOff("count_rockets", false);
	private final Option.Switch potions = this.options.onOff("count_potions", false);
	private final Look look = new Look(this.options, true);
	private final List<Counted> counted = new ArrayList<>();

	ItemCounter() {
		super("item_counter", Icon.BAG, Spot.at(Anchor.BOTTOM, 0, -64).shown(false));
	}

	@Override
	public HudSize size(HudFrame frame) {
		this.counted.clear();
		if (this.isPlaying()) {
			ItemStack hand = this.game.player.getMainHandItem();
			this.count(this.held.on() && !hand.isEmpty() && hand.getMaxStackSize() > 1, item -> ItemStack.isSameItemSameComponents(item, hand));
			this.count(this.totems.on(), item -> item.is(Items.TOTEM_OF_UNDYING));
			this.count(this.arrows.on(), item -> item.is(ItemTags.ARROWS));
			this.count(this.apples.on(), item -> item.is(Items.GOLDEN_APPLE) || item.is(Items.ENCHANTED_GOLDEN_APPLE));
			this.count(this.pearls.on(), item -> item.is(Items.ENDER_PEARL));
			this.count(this.rockets.on(), item -> item.is(Items.FIREWORK_ROCKET));
			this.count(this.potions.on(), item -> item.is(Items.POTION) || item.is(Items.SPLASH_POTION) || item.is(Items.LINGERING_POTION));
		}
		if (this.counted.isEmpty()) {
			return frame.editing() ? new HudSize(3 * 32 + 2 * EDGE, ITEM + 2 * EDGE) : HudSize.NOTHING;
		}
		return this.layout.get() == Armor.Layout.UPRIGHT
				? new HudSize(this.widest(frame.canvas()) + 2 * EDGE, this.counted.size() * 18 - 2 + 2 * EDGE)
				: new HudSize(this.counted.size() * (this.widest(frame.canvas()) + 6) - 6 + 2 * EDGE, ITEM + 2 * EDGE);
	}

	private float widest(Canvas canvas) {
		float widest = 0;
		for (Counted one : this.counted) {
			widest = Math.max(widest, this.look.width(canvas, Component.literal(Integer.toString(one.count))));
		}
		return ITEM + 3 + widest;
	}

	private void count(boolean wanted, Predicate<ItemStack> kind) {
		if (!wanted) {
			return;
		}
		Inventory inventory = this.game.player.getInventory();
		ItemStack first = null;
		int count = 0;
		for (int i = 0; i < inventory.getContainerSize(); i++) {
			ItemStack item = inventory.getItem(i);
			if (!item.isEmpty() && kind.test(item)) {
				first = first == null ? item : first;
				count += item.getCount();
			}
		}
		ItemStack found = first;
		if (found != null && this.counted.stream().noneMatch(other -> ItemStack.isSameItemSameComponents(other.item, found))) {
			this.counted.add(new Counted(found, count));
		}
	}

	@Override
	public void draw(HudFrame frame) {
		Canvas canvas = frame.canvas();
		HudSize size = this.size(frame);
		this.look.drawBehind(canvas, 0, 0, size.width(), size.height());
		if (this.counted.isEmpty()) {
			for (int i = 0; i < 3; i++) {
				canvas.icon(Icon.CUBE, EDGE + 32 * i + 8, size.height() / 2, 12, Palette.PURPLE_LIGHT);
				this.look.draw(canvas, Component.literal("64"), EDGE + 32 * i + 18, size.height() / 2, this.look.text.now());
			}
			return;
		}
		float x = EDGE;
		float y = EDGE;
		float step = this.widest(canvas) + 6;
		for (Counted one : this.counted) {
			canvas.move(x, y);
			canvas.graphics().item(one.item, 0, 0);
			canvas.moveBack();
			this.look.draw(canvas, Component.literal(Integer.toString(one.count)), x + ITEM + 3, y + ITEM / 2f, this.look.text.now());
			if (this.layout.get() == Armor.Layout.UPRIGHT) {
				y += 18;
			} else {
				x += step;
			}
		}
	}
}
