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
import java.util.Comparator;
import java.util.List;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.Hud;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;

/** The effects of potions and the like as a list, with their names and how long they last. */
public final class Effects extends OwnElement {
	private static final int ICON = 18;
	private static final float STEP = 21;
	private static final float EDGE = 3;
	private static final int ENDING = 200;

	private final Option.Switch names = this.options.onOff("names", true);
	private final Option.Switch replace = this.options.onOff("hide_icons", true);
	private final Look look = new Look(this.options, true);
	private static boolean replaces;

	/** An effect as it is shown. */
	private record Shown(Holder<MobEffect> effect, Component name, Component time, boolean ending) {
	}

	private List<Shown> shown = List.of();

	Effects() {
		super("effects", Icon.BOTTLE, Spot.at(Anchor.LEFT, 4, 0).shown(false));
	}

	/** Whether the game's own icons aren't needed because the list is there. */
	public static boolean replacesIcons() {
		return replaces;
	}

	static void replaces(boolean shown, Effects list) {
		replaces = shown && list.replace.on();
	}

	/** @param level 0 is the first one, which has no number */
	public static Component withLevel(Component name, int level) {
		return level == 0 ? name : Component.empty().append(name).append(" ").append(level(level));
	}

	public static Component level(int level) {
		return level < 10 ? Component.translatable("enchantment.level." + (level + 1)) : Component.literal(Integer.toString(level + 1));
	}

	public static String time(MobEffectInstance effect) {
		return effect.isInfiniteDuration() ? "∞" : SmallTexts.duration(effect.getDuration() / 20);
	}

	@Override
	public HudSize size(HudFrame frame) {
		List<Shown> now = new ArrayList<>();
		if (this.isPlaying()) {
			this.game.player.getActiveEffects().stream().filter(MobEffectInstance::showIcon)
					.sorted(Comparator.comparing(MobEffectInstance::isInfiniteDuration).thenComparing(MobEffectInstance::getDuration).reversed())
					.forEach(effect -> now.add(new Shown(effect.getEffect(), withLevel(effect.getEffect().value().getDisplayName(), effect.getAmplifier()),
							Component.literal(time(effect)), !effect.isInfiniteDuration() && effect.getDuration() < ENDING)));
		}
		if (now.isEmpty() && frame.editing() && this.isPlaying()) {
			now.add(new Shown(MobEffects.SPEED, withLevel(MobEffects.SPEED.value().getDisplayName(), 1), Component.literal("1:30"), false));
			now.add(new Shown(MobEffects.FIRE_RESISTANCE, MobEffects.FIRE_RESISTANCE.value().getDisplayName(), Component.literal("0:08"), true));
		}
		this.shown = now;
		if (now.isEmpty()) {
			return frame.editing() ? new HudSize(90, STEP + 2 * EDGE) : HudSize.NOTHING;
		}
		float text = 0;
		for (Shown one : now) {
			text = Math.max(text, this.look.width(frame.canvas(), one.time));
			text = this.names.on() ? Math.max(text, this.look.width(frame.canvas(), one.name)) : text;
		}
		return new HudSize(ICON + 5 + text + 2 * EDGE + 2, now.size() * STEP - (STEP - ICON) + 2 * EDGE);
	}

	@Override
	public void draw(HudFrame frame) {
		Canvas canvas = frame.canvas();
		HudSize size = this.size(frame);
		this.look.drawBehind(canvas, 0, 0, size.width(), size.height());
		if (this.shown.isEmpty()) {
			canvas.icon(Icon.BOTTLE, EDGE + ICON / 2f, size.height() / 2, 13, Palette.PURPLE_LIGHT);
			this.look.draw(canvas, this.name(), EDGE + ICON + 5, size.height() / 2, this.look.text.now());
		}
		float y = EDGE;
		for (Shown one : this.shown) {
			canvas.move(EDGE, y);
			canvas.graphics().blitSprite(GuiPipeline.TEXTURED, Hud.getMobEffectSprite(one.effect), 0, 0, ICON, ICON);
			canvas.moveBack();
			float x = EDGE + ICON + 5;
			int time = one.ending ? Colors.BAD : this.look.label.now();
			if (this.names.on()) {
				this.look.draw(canvas, one.name, x, y + 4.5f, this.look.text.now());
				this.look.draw(canvas, one.time, x, y + 13.5f, time);
			} else {
				this.look.draw(canvas, one.time, x, y + ICON / 2f, time);
			}
			y += STEP;
		}
	}
}
