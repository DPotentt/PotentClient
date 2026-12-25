package io.github.dpotentt.potentclient.features;

import io.github.dpotentt.potentclient.feature.Feature;
import io.github.dpotentt.potentclient.feature.Features;
import io.github.dpotentt.potentclient.feature.Option;
import io.github.dpotentt.potentclient.ui.Texts;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

/** More in the boxes next to the mouse: how long a tool lasts, and room for long ones. */
public final class Tooltips extends Feature {
	private final Option.Switch durability = this.options.onOff("tool_durability", true);
	private final Option.Switch scroll = this.options.onOff("scroll_tooltip", true);

	private long shownAt;
	private int width;
	private int height;
	private int offset;

	public Tooltips() {
		super("tooltips", Group.SCREEN, Icon.CHAT, true);
	}

	static boolean isWanted(Food.When when) {
		return when == Food.When.ALWAYS || when == Food.When.SHIFT && Minecraft.getInstance().hasShiftDown();
	}

	/** Asked for every item that the mouse is over (see ItemStackMixin). */
	public static @Nullable TooltipComponent picture(ItemStack stack) {
		TooltipComponent food = Features.FOOD.isOn() ? Features.FOOD.tooltip(stack) : null;
		return food != null ? food : Features.BOX_PREVIEW.contents(stack);
	}

	/** @return how one of our pictures is drawn, or nothing if it isn't one of ours */
	public static @Nullable ClientTooltipComponent drawn(TooltipComponent component) {
		return switch (component) {
			case Food.Values values -> new FoodTooltip(values);
			case BoxPreview.Contents contents -> new ContentsTooltip(contents);
			default -> null;
		};
	}

	/** @param lines what the game says about an item */
	public void describe(ItemStack stack, List<Component> lines) {
		if (this.durability.on() && stack.isDamaged()) {
			int most = stack.getMaxDamage();
			lines.add(Texts.of("tooltip.durability", most - stack.getDamageValue(), most).withStyle(ChatFormatting.GRAY));
		}
	}

	/** Called when one is drawn. @return how far it has been moved with the wheel */
	public int scrolled(int width, int height, int top, int screen) {
		long now = Util.getMillis();
		if (now - this.shownAt > 200 || this.width != width || this.height != height) {
			this.offset = 0;
		}
		this.shownAt = now;
		this.width = width;
		this.height = height;
		int above = Math.max(0, 4 - top);
		int below = Math.max(0, top + height + 4 - screen);
		this.offset = Math.clamp(this.offset, -below, above);
		return this.offset;
	}

	/** @return whether the wheel has moved a box that doesn't fit on the screen */
	public boolean scroll(double by, int screen) {
		if (!this.scroll.on() || Util.getMillis() - this.shownAt > 200 || this.height + 8 <= screen || by == 0) {
			return false;
		}
		this.offset += (int) Math.round(by * 12);
		return true;
	}
}
