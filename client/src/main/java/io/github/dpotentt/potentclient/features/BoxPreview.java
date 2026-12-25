package io.github.dpotentt.potentclient.features;

import io.github.dpotentt.potentclient.feature.Feature;
import io.github.dpotentt.potentclient.feature.Features;
import io.github.dpotentt.potentclient.feature.Option;
import io.github.dpotentt.potentclient.feature.Options;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import org.jspecify.annotations.Nullable;

/** Shows what is in a shulker box while the mouse is over it. */
public final class BoxPreview extends Feature {
	private static final int SLOTS = 27;
	/** By the number of the dye, from white to black. The colours on the game's maps are others: purple is nearly red there. */
	private static final int[] DYES = {0xE8ECEC, 0xF0761A, 0xBD44B3, 0x3AAFD9, 0xF8C627, 0x70B919, 0xED8DAC, 0x555C60,
			0x9A9A92, 0x158991, 0x8A3BC2, 0x3A45B0, 0x7D5130, 0x5E7C1B, 0xB02E26, 0x2A2A30};

	enum Shape {
		HOTBAR, CHEST, ROUNDED, SQUARE, NONE
	}

	enum Order {
		SLOTS, MOST, NAME
	}

	/** What is in a box. @param fill and line are colours, tint is one for the pictures of slots, and used is how many of its slots have something in them */
	record Contents(List<ItemStack> items, int fill, int line, int tint, int used) implements TooltipComponent {
	}

	private final Option.Choice<Food.When> when = this.options.choice("box_contents", Food.When.ALWAYS);
	final Option.Range size = this.options.number("box_size", 1, 0.5f, 2, 0.1f, Options::percent);
	final Option.Range columns = this.options.number("box_columns", 9, 3, 18, 1, Options::whole);
	private final Option.Switch compact = this.options.onOff("box_compact", false);
	private final Option.Switch empty = this.options.onOff("box_empty", true);
	private final Option.Choice<Order> order = this.options.choice("box_order", Order.SLOTS);
	final Option.Switch counts = this.options.onOff("box_counts", true);
	final Option.Switch used = this.options.onOff("box_used", false);
	private final Option.Switch list = this.options.onOff("box_list", false);
	final Option.Choice<Shape> shape = this.options.choice("box_shape", Shape.HOTBAR);
	private final Option.Switch colored = this.options.onOff("box_colored", true);
	private final Option.Range opacity = this.options.number("box_opacity", 0.35f, 0, 1, 0.05f, Options::percent);
	private final Option.Color background = this.options.color("background_color", 0x592A2438);
	private final Option.Color line = this.options.color("border_color", 0xE62A2438);
	final Option.Color cells = this.options.color("cell_color", 0x59000000);

	public BoxPreview() {
		super("box_preview", Group.SCREEN, Icon.BAG, true);
	}

	@Nullable TooltipComponent contents(ItemStack stack) {
		ItemContainerContents contents = stack.get(DataComponents.CONTAINER);
		if (!this.isOn() || contents == null || contents.equals(ItemContainerContents.EMPTY) || !Tooltips.isWanted(this.when.get())) {
			return null;
		}
		NonNullList<ItemStack> slots = NonNullList.withSize(SLOTS, ItemStack.EMPTY);
		contents.copyInto(slots);
		int used = (int) slots.stream().filter(item -> !item.isEmpty()).count();
		int fill = this.background.now();
		int line = this.line.now();
		int tint = 0xFFFFFFFF;
		if (this.colored.on() && stack.getItem() instanceof BlockItem item && item.getBlock() instanceof ShulkerBoxBlock box) {
			DyeColor dye = box.getColor();
			int color = (dye == null ? box.defaultMapColor().col : DYES[dye.getId()]) | 0xFF000000;
			fill = Palette.fade(color, this.opacity.get());
			line = Palette.fade(color, 0.9f);
			tint = Palette.mix(0xFFFFFFFF, color, 0.65f);
		}
		return new Contents(this.arranged(slots), fill, line, tint, used);
	}

	private List<ItemStack> arranged(List<ItemStack> slots) {
		List<ItemStack> all = this.compact.on() ? together(slots) : new ArrayList<>(slots);
		int places = all.size();
		if (this.order.get() != Order.SLOTS || !this.empty.on()) {
			all.removeIf(ItemStack::isEmpty);
		}
		switch (this.order.get()) {
			case MOST -> all.sort(Comparator.comparingInt(ItemStack::getCount).reversed());
			case NAME -> all.sort(Comparator.comparing(item -> item.getHoverName().getString(), String.CASE_INSENSITIVE_ORDER));
			case SLOTS -> {
			}
		}
		// Sorted ones come first, and the empty slots after them.
		while (this.empty.on() && all.size() < places) {
			all.add(ItemStack.EMPTY);
		}
		return all;
	}

	/** The same things are counted together, however many there are. */
	private static List<ItemStack> together(List<ItemStack> slots) {
		List<ItemStack> all = new ArrayList<>();
		for (ItemStack stack : slots) {
			ItemStack same = all.stream().filter(other -> ItemStack.isSameItemSameComponents(other, stack)).findFirst().orElse(null);
			if (same != null) {
				same.grow(stack.getCount());
			} else if (!stack.isEmpty()) {
				all.add(stack.copy());
			}
		}
		return all;
	}

	/** @return whether the game's own list of a few things in the box is left out (see ItemStackMixin), also while the picture waits for the Shift key */
	public static boolean replacesList(DataComponentType<?> type) {
		BoxPreview own = Features.BOX_PREVIEW;
		return type == DataComponents.CONTAINER && own.isOn() && !own.list.on() && own.when.get() != Food.When.NEVER;
	}
}
