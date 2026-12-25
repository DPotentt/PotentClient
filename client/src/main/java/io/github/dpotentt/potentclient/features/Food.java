package io.github.dpotentt.potentclient.features;

import io.github.dpotentt.potentclient.feature.Feature;
import io.github.dpotentt.potentclient.feature.Option;
import io.github.dpotentt.potentclient.feature.Options;
import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.draw.Stencil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ARGB;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodData;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.Consumable;
import net.minecraft.world.item.consume_effects.ApplyStatusEffectsConsumeEffect;
import net.minecraft.world.item.consume_effects.ConsumeEffect;
import org.jspecify.annotations.Nullable;

/** Shows the saturation, which the game keeps to itself, and what the food in the hand would do. */
public final class Food extends Feature {
	/** When something is shown. */
	public enum When {
		ALWAYS, SHIFT, NEVER
	}

	public enum Tooltip {
		ICONS, NUMBERS
	}

	/** What a food gives, for the box next to the mouse. */
	record Values(int nutrition, float saturation, boolean numbers) implements TooltipComponent {
	}

	/** What the player has after eating. */
	private record After(int food, float saturation, float health) {
	}

	static final Identifier EMPTY = Identifier.withDefaultNamespace("hud/food_empty");
	static final Identifier HALF = Identifier.withDefaultNamespace("hud/food_half");
	static final Identifier FULL = Identifier.withDefaultNamespace("hud/food_full");
	private static final Identifier HEART = Identifier.withDefaultNamespace("hud/heart/full");
	private static final Identifier HALF_HEART = Identifier.withDefaultNamespace("hud/heart/half");
	private static final int ICONS = 10;
	private static final int STEP = 8;
	private static final int SIZE = 9;
	private static final int MOST = 20;

	private final Option.Switch saturation = this.options.onOff("saturation", true);
	final Option.Color color = this.options.color("saturation_color", 0xFFFFC93C);
	private final Option.Switch held = this.options.onOff("held_food", true);
	private final Option.Color gain = this.options.color("saturation_gain_color", 0xFFFF9F1C);
	private final Option.Switch offhand = this.options.onOff("offhand_food", true);
	private final Option.Switch health = this.options.onOff("health_gain", true);
	private final Option.Range flash = this.options.number("flash_strength", 0.7f, 0.1f, 1, 0.05f, Options::percent);
	private final Option.Range speed = this.options.number("flash_duration", 1.2f, 0.4f, 4, 0.1f, Options::seconds);
	private final Option.Switch exhaustion = this.options.onOff("exhaustion", false);
	private final Option.Color exhaustionColor = this.options.color("exhaustion_color", 0xB0FFFFFF);
	private final Option.Choice<When> tooltip = this.options.choice("food_tooltip", When.ALWAYS);
	private final Option.Choice<Tooltip> tooltipStyle = this.options.choice("food_tooltip_style", Tooltip.ICONS);

	public Food() {
		super("food", Group.SCREEN, Icon.APPLE, true);
	}

	private float flash() {
		return this.flash.get() * Waves.at(this.speed.get() * 1000);
	}

	/** Draws over the game's own food bar. @param right the end of the bar, where it begins to fill */
	public void drawFood(GuiGraphicsExtractor graphics, Player player, int y, int right) {
		Canvas canvas = Canvas.of(graphics);
		FoodData food = player.getFoodData();
		if (this.exhaustion.on()) {
			this.drawExhaustion(canvas, player, y, right);
		}
		float saturation = food.getSaturationLevel();
		if (this.saturation.on()) {
			this.outlines(canvas, y, right, 0, saturation, this.color.now());
		}
		After after = this.held.on() ? this.after(player) : null;
		if (after == null) {
			return;
		}
		float flash = this.flash();
		for (int i = food.getFoodLevel() / 2; i * 2 < after.food; i++) {
			int x = right - i * STEP - SIZE;
			graphics.blitSprite(GuiPipeline.TEXTURED, i * 2 + 1 == after.food ? HALF : FULL, x, y, SIZE, SIZE, ARGB.white(flash));
		}
		if (this.saturation.on()) {
			this.outlines(canvas, y, right, saturation, after.saturation, Palette.fade(this.gain.now(), flash));
		}
	}

	/** Draws around the drumsticks from one saturation to another. They fill from the right to the left. */
	private void outlines(Canvas canvas, int y, int right, float from, float to, int color) {
		Stencil stencil = Stencil.of(EMPTY);
		for (int i = (int) (from / 2); i < ICONS && i * 2 < to; i++) {
			float start = Math.max(0, from / 2 - i);
			float end = Math.min(1, to / 2 - i);
			canvas.stencil(stencil, right - i * STEP - SIZE, y, SIZE, 1 - end, 1 - start, color);
		}
	}

	/** How close the player is to losing the next point. Servers don't tell that, so it only works in singleplayer. */
	private void drawExhaustion(Canvas canvas, Player player, int y, int right) {
		var server = Minecraft.getInstance().getSingleplayerServer();
		ServerPlayer there = server == null ? null : server.getPlayerList().getPlayer(player.getUUID());
		if (there != null) {
			float part = Math.min(1, there.getFoodData().exhaustionLevel / 4);
			float width = (ICONS * STEP + 1) * part;
			canvas.fill(right - width, y + SIZE, width, 1, this.exhaustionColor.now());
		}
	}

	private static @Nullable FoodProperties food(ItemStack stack) {
		return stack.isEmpty() ? null : stack.get(DataComponents.FOOD);
	}

	private @Nullable After after(Player player) {
		ItemStack stack = player.getMainHandItem();
		FoodProperties food = food(stack);
		if (food == null && this.offhand.on()) {
			stack = player.getOffhandItem();
			food = food(stack);
		}
		if (food == null || !player.canEat(food.canAlwaysEat())) {
			return null;
		}
		int level = Math.min(MOST, player.getFoodData().getFoodLevel() + food.nutrition());
		float saturation = Math.min(level, player.getFoodData().getSaturationLevel() + food.saturation());
		return new After(level, saturation, player.getHealth() + heals(level, saturation) + regenerates(stack));
	}

	/** While there are at least 18 points of food, 6 points of exhaustion are paid for a point of health, and 4 are worth one of saturation or food. */
	private static float heals(int food, float saturation) {
		return food < 18 ? 0 : (saturation + food - 17) * 4 / 6;
	}

	/** Golden apples and the like. */
	private static float regenerates(ItemStack stack) {
		Consumable consumable = stack.get(DataComponents.CONSUMABLE);
		float health = 0;
		if (consumable != null) {
			for (ConsumeEffect effect : consumable.onConsumeEffects()) {
				if (effect instanceof ApplyStatusEffectsConsumeEffect applies && applies.probability() >= 1) {
					for (MobEffectInstance one : applies.effects()) {
						health += one.is(MobEffects.REGENERATION) ? (float) (one.getDuration() / Math.max(1, 50 >> one.getAmplifier())) : 0;
					}
				}
			}
		}
		return health;
	}

	/** Draws over the game's own hearts. */
	public void drawHealth(GuiGraphicsExtractor graphics, Player player, int left, int y, int rowHeight, float most) {
		if (!this.health.on() || !this.held.on() || player.getHealth() >= most) {
			return;
		}
		After after = this.after(player);
		if (after == null) {
			return;
		}
		int now = (int) Math.ceil(player.getHealth());
		int then = (int) Math.min(Math.ceil(most), Math.floor(after.health));
		int color = ARGB.white(this.flash());
		for (int i = now / 2; i * 2 < then; i++) {
			Identifier sprite = i * 2 + 1 == then ? HALF_HEART : HEART;
			graphics.blitSprite(GuiPipeline.TEXTURED, sprite, left + i % ICONS * STEP, y - i / ICONS * rowHeight, SIZE, SIZE, color);
		}
	}

	/** @return what is added to the box next to the mouse, or nothing */
	public @Nullable TooltipComponent tooltip(ItemStack stack) {
		FoodProperties food = food(stack);
		if (food == null || !Tooltips.isWanted(this.tooltip.get())) {
			return null;
		}
		return new Values(food.nutrition(), food.saturation(), this.tooltipStyle.get() == Tooltip.NUMBERS);
	}
}
