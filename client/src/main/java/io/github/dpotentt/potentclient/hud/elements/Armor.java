package io.github.dpotentt.potentclient.hud.elements;

import io.github.dpotentt.potentclient.feature.Option;
import io.github.dpotentt.potentclient.hud.Anchor;
import io.github.dpotentt.potentclient.hud.HudFrame;
import io.github.dpotentt.potentclient.hud.HudSize;
import io.github.dpotentt.potentclient.hud.Slots;
import io.github.dpotentt.potentclient.hud.Spot;
import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

/** What the player wears and holds, and how long it will last. */
final class Armor extends OwnElement {
	enum Layout {
		UPRIGHT, LEVEL
	}

	enum Durability {
		NUMBER, PERCENT, NONE
	}

	/** Where the numbers are if the things are next to each other. */
	enum Numbers {
		BELOW, ABOVE
	}

	private static final EquipmentSlot[] WORN = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
	private static final int ITEM = 16;
	private static final int STEP = 18;
	private static final float EDGE = 3;
	private static final float BAR = 2;
	/** Next to a thing, where the bar is below the number and shouldn't be tiny. */
	private static final float SHORTEST = 20;
	/** What the game shows in the inventory where nothing is worn. */
	private static final Identifier[] EMPTY = Stream.of("helmet", "chestplate", "leggings", "boots")
			.map(name -> Identifier.withDefaultNamespace("container/slot/" + name)).toArray(Identifier[]::new);
	/** Below that part of its durability, a thing blinks. */
	private static final float LOW = 0.1f;

	private final Option.Choice<Layout> layout = this.options.choice("layout", Layout.UPRIGHT);
	private final Option.Choice<Durability> durability = this.options.choice("durability", Durability.NUMBER);
	private final Option.Switch bar = this.options.onOff("durability_bar", true);
	private final Option.Switch held = this.options.onOff("held_items", true);
	private final Option.Switch heldDurability = this.heldDurability();
	private final Option.Switch colored = this.options.onOff("colored", true);
	private final Option.Switch slots = this.options.onOff("slots", true);
	private final Option.Switch blink = this.options.onOff("low_blink", true);
	private final Option.Choice<Numbers> numbers = this.options.choice("numbers", Numbers.BELOW);
	private final Option.Switch mirrored = this.options.onOff("text_left", true);
	private final Look look = new Look(this.options, false);

	private final List<ItemStack> items = new ArrayList<>();
	/** How many of them the player wears. What comes after them is in the hands. */
	private int worn;
	private boolean hasBars;
	private float textWidth;

	Armor() {
		super("armor", Icon.SHIELD, Spot.at(Anchor.BOTTOM_RIGHT, -4, -4));
	}

	@Override
	public HudSize size(HudFrame frame) {
		this.items.clear();
		this.worn = Integer.MAX_VALUE;
		if (this.isPlaying()) {
			LocalPlayer player = this.game.player;
			for (EquipmentSlot slot : WORN) {
				this.add(player.getItemBySlot(slot));
			}
			if (this.held.on()) {
				this.worn = this.items.size();
				this.add(player.getMainHandItem());
				this.add(player.getOffhandItem());
			}
		}
		if (this.items.isEmpty() && !frame.editing()) {
			return HudSize.NOTHING;
		}
		int count = this.items.isEmpty() ? WORN.length : this.items.size();
		this.textWidth = this.hasText() && this.items.isEmpty() ? this.look.width(frame.canvas(), Component.literal("100%")) : 0;
		this.hasBars = this.bar.on() && this.items.isEmpty();
		for (int i = 0; i < this.items.size(); i++) {
			this.textWidth = Math.max(this.textWidth, this.look.width(frame.canvas(), this.text(i)));
			this.hasBars |= this.bar.on() && this.hasDurability(i);
		}
		if (this.slots.on()) {
			// The bar is inside of the slot.
			return this.layout.get() == Layout.UPRIGHT ? new HudSize(Slots.length(1) + (this.textWidth > 0 ? this.textWidth + 3 : 0), Slots.length(count))
					: new HudSize(Slots.length(count), Slots.length(1) + (this.textWidth > 0 ? Look.LINE - 1 : 0));
		}
		if (this.layout.get() == Layout.UPRIGHT) {
			return new HudSize(ITEM + (this.besideWidth() > 0 ? this.besideWidth() + 4 : 0) + 2 * EDGE, count * STEP - 2 + 2 * EDGE);
		}
		return new HudSize(count * this.step() - 2 + 2 * EDGE, ITEM + (this.hasBars ? BAR + 2 : 0) + (this.textWidth > 0 ? Look.LINE : 0) + 2 * EDGE);
	}

	/** Only means something while they are shown at all. */
	private Option.Switch heldDurability() {
		Option.Switch[] made = new Option.Switch[1];
		this.options.when(this.held::on, () -> made[0] = this.options.onOff("held_durability", true));
		return made[0];
	}

	/** @return how far down the things are, because the numbers are above them */
	private float above() {
		return this.numbers.get() == Numbers.ABOVE && this.layout.get() == Layout.LEVEL && this.textWidth > 0 ? Look.LINE : 0;
	}

	private void add(ItemStack item) {
		if (!item.isEmpty()) {
			this.items.add(item);
		}
	}

	private boolean hasText() {
		return this.durability.get() != Durability.NONE;
	}

	/** How much room the numbers and the bars need next to the things. */
	private float besideWidth() {
		return this.hasBars ? Math.max(SHORTEST, this.textWidth) : this.textWidth;
	}

	/** Whether to show how long it will last. */
	private boolean hasDurability(int index) {
		return this.items.get(index).isDamageableItem() && (index < this.worn || this.heldDurability.on());
	}

	private float step() {
		return Math.max(STEP, this.textWidth + 4);
	}

	private static float left(ItemStack item) {
		return 1 - (float) item.getDamageValue() / item.getMaxDamage();
	}

	private Component text(int index) {
		ItemStack item = this.items.get(index);
		if (!this.hasDurability(index)) {
			return item.getCount() > 1 ? Component.literal(Integer.toString(item.getCount())) : Component.empty();
		}
		return switch (this.durability.get()) {
			case NUMBER -> Component.literal(Integer.toString(item.getMaxDamage() - item.getDamageValue()));
			case PERCENT -> Component.literal((int) Math.ceil(left(item) * 100) + "%");
			case NONE -> Component.empty();
		};
	}

	@Override
	public void draw(HudFrame frame) {
		Canvas canvas = frame.canvas();
		HudSize size = this.size(frame);
		if (this.slots.on()) {
			this.drawSlots(canvas, size);
			return;
		}
		this.look.drawBehind(canvas, 0, 0, size.width(), size.height());
		boolean upright = this.layout.get() == Layout.UPRIGHT;
		int count = this.items.isEmpty() ? WORN.length : this.items.size();
		for (int i = 0; i < count; i++) {
			float x = upright ? this.mirrored.on() ? size.width() - EDGE - ITEM : EDGE : EDGE + i * this.step() + (this.step() - 2 - ITEM) / 2;
			float y = upright ? EDGE + i * STEP : EDGE + this.above();
			if (this.items.isEmpty()) {
				canvas.icon(Icon.SHIELD, x + ITEM / 2f, y + ITEM / 2f, 13, Palette.PURPLE_LIGHT);
				this.drawText(canvas, this.hasText() ? Component.literal("100%") : Component.empty(), upright, x, y, Colors.GOOD);
				this.drawBar(canvas, 1, upright, x, y);
				continue;
			}
			ItemStack item = this.items.get(i);
			boolean lasts = this.hasDurability(i);
			boolean low = lasts && left(item) < LOW;
			if (low && this.blink.on() && Util.getMillis() / 400 % 2 == 0) {
				canvas.box(x - 1, y - 1, ITEM + 2, ITEM + 2, 4, 0x80F87171);
			}
			canvas.move(x, y);
			canvas.graphics().item(item, 0, 0);
			canvas.moveBack();
			// How many there are is always worth knowing.
			this.drawText(canvas, this.text(i), upright, x, y, lasts && this.colored.on() ? Colors.of(left(item)) : this.look.text.now());
			if (lasts) {
				this.drawBar(canvas, left(item), upright, x, y);
			}
		}
	}

	private void drawSlots(Canvas canvas, HudSize size) {
		boolean upright = this.layout.get() == Layout.UPRIGHT;
		boolean mirrored = this.mirrored.on();
		int count = this.items.isEmpty() ? WORN.length : this.items.size();
		float left = upright && mirrored ? size.width() - Slots.length(1) : 0;
		float numbers = this.above();
		float top = numbers > 0 ? numbers - 1 : 0;
		Slots.draw(canvas, left, top, upright ? 1 : count, upright ? count : 1, 0xFFFFFFFF);
		for (int i = 0; i < count; i++) {
			float x = left + Slots.EDGE + (upright ? 0 : i * Slots.STEP);
			float y = top + Slots.EDGE + (upright ? i * Slots.STEP : 0);
			Component text;
			float part = 1;
			boolean lasts = true;
			if (this.items.isEmpty()) {
				canvas.move(x, y);
				canvas.graphics().blitSprite(GuiPipeline.TEXTURED, EMPTY[i], 0, 0, ITEM, ITEM);
				canvas.moveBack();
				text = this.hasText() ? Component.literal("100%") : Component.empty();
			} else {
				ItemStack item = this.items.get(i);
				lasts = this.hasDurability(i);
				part = lasts ? left(item) : 1;
				text = this.text(i);
				if (part < LOW && this.blink.on() && Util.getMillis() / 400 % 2 == 0) {
					canvas.fill(x, y, ITEM, ITEM, 0x99F87171);
				}
				canvas.move(x, y);
				canvas.graphics().item(item, 0, 0);
				canvas.moveBack();
			}
			if (lasts && this.bar.on()) {
				Slots.bar(canvas, x, y, part, this.colored.on() ? Colors.of(part) : this.look.text.now());
			}
			int color = lasts && this.colored.on() ? Colors.of(part) : this.look.text.now();
			if (!upright) {
				this.look.drawFitted(canvas, text, x + ITEM / 2f, numbers > 0 ? top - Look.LINE / 2 : Slots.length(1) + Look.LINE / 2, Slots.STEP - 1, color);
			} else if (mirrored) {
				this.look.drawRight(canvas, text, left - 3, y + ITEM / 2f, color);
			} else {
				this.look.draw(canvas, text, x + ITEM + Slots.EDGE + 3, y + ITEM / 2f, color);
			}
		}
	}

	private void drawText(Canvas canvas, Component text, boolean upright, float x, float y, int color) {
		// The number and the bar are in the middle together.
		float middle = y + ITEM / 2f - (this.hasBars ? BAR : 0);
		if (!upright) {
			float lower = y + ITEM + (this.hasBars ? BAR + 2 : 0) + Look.LINE / 2;
			this.look.drawCentered(canvas, text, x + ITEM / 2f, this.above() > 0 ? y - Look.LINE / 2 : lower, color);
		} else if (this.mirrored.on()) {
			this.look.drawRight(canvas, text, x - 4, middle, color);
		} else {
			this.look.draw(canvas, text, x + ITEM + 4, middle, color);
		}
	}

	private void drawBar(Canvas canvas, float left, boolean upright, float x, float y) {
		if (!this.bar.on()) {
			return;
		}
		float width = upright ? this.besideWidth() : ITEM;
		float start = !upright ? x : this.mirrored.on() ? x - 4 - width : x + ITEM + 4;
		float top = !upright ? y + ITEM + 1 : y + ITEM / 2f + (this.hasText() ? 4 : -BAR / 2);
		canvas.fill(start - 0.5f, top - 0.5f, width + 1, BAR + 1, 0xB3000000);
		canvas.fill(start, top, width * left, BAR, this.colored.on() ? Colors.of(left) : this.look.text.now());
	}
}
