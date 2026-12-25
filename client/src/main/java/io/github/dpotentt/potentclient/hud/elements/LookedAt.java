package io.github.dpotentt.potentclient.hud.elements;

import io.github.dpotentt.potentclient.feature.Option;
import io.github.dpotentt.potentclient.hud.Anchor;
import io.github.dpotentt.potentclient.hud.HudFrame;
import io.github.dpotentt.potentclient.hud.HudSize;
import io.github.dpotentt.potentclient.hud.Spot;
import io.github.dpotentt.potentclient.ui.Texts;
import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import java.util.Locale;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import org.jspecify.annotations.Nullable;

/** What the crosshair points at: the block or the creature, and which mod it is from. */
final class LookedAt extends OwnElement {
	private static final float HEIGHT = 27;
	private static final int ITEM = 16;
	private static final float EDGE = 5;

	private final Option.Switch blocks = this.options.onOff("show_blocks", true);
	private final Option.Switch entities = this.options.onOff("show_entities", true);
	private final Option.Switch mod = this.options.onOff("mod_name", true);
	private final Option.Switch tool = this.options.onOff("right_tool", true);
	private final Option.Switch progress = this.options.onOff("progress", true);
	private final Look look = new Look(this.options, true);

	private @Nullable Object found;
	private Component title = Component.empty();
	private Component below = Component.empty();
	private int belowColor;
	private ItemStack item;

	LookedAt() {
		super("looked_at", Icon.INFO, Spot.at(Anchor.TOP, 0, 4).shown(false));
	}

	private static String modName(Identifier id) {
		return id.getNamespace().equals("minecraft") ? "Minecraft"
				: FabricLoader.getInstance().getModContainer(id.getNamespace()).map(mod -> mod.getMetadata().getName()).orElse(id.getNamespace());
	}

	private void look(boolean editing) {
		this.found = null;
		this.item = null;
		if (this.isPlaying() && this.blocks.on() && this.game.hitResult instanceof BlockHitResult hit) {
			BlockState state = this.game.level.getBlockState(hit.getBlockPos());
			if (!state.isAir()) {
				this.found = state;
				this.title = state.getBlock().getName();
				this.item = new ItemStack(state.getBlock());
				boolean right = this.game.player.hasCorrectToolForDrops(state);
				if (this.tool.on() && !right) {
					this.below = Texts.of("looked_at.wrong_tool");
					this.belowColor = Colors.BAD;
				} else {
					this.describe(BuiltInRegistries.BLOCK.getKey(state.getBlock()));
				}
			}
		} else if (this.isPlaying() && this.entities.on() && this.game.hitResult instanceof EntityHitResult hit) {
			Entity entity = hit.getEntity();
			this.found = entity;
			this.title = entity.getDisplayName();
			if (entity instanceof LivingEntity living) {
				this.below = Component.literal(String.format(Locale.ROOT, "%.0f / %.0f ♥", Math.ceil(living.getHealth()) / 2, living.getMaxHealth() / 2));
				this.belowColor = Colors.of(living.getHealth() / living.getMaxHealth());
			} else {
				this.describe(BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()));
			}
		}
		if (this.found == null && editing) {
			this.found = this;
			this.title = Component.translatable("block.minecraft.grass_block");
			this.below = Component.literal("Minecraft");
			this.belowColor = this.look.label.now();
		}
	}

	private void describe(Identifier id) {
		this.below = this.mod.on() ? Component.literal(modName(id)) : Component.empty();
		this.belowColor = this.look.label.now();
	}

	@Override
	public HudSize size(HudFrame frame) {
		this.look(frame.editing());
		if (this.found == null) {
			return HudSize.NOTHING;
		}
		float text = Math.max(this.look.width(frame.canvas(), this.title), this.look.width(frame.canvas(), this.below));
		return new HudSize(text + 2 * EDGE + (this.hasPicture() ? ITEM + 5 : 0), HEIGHT);
	}

	private boolean hasPicture() {
		return this.found == this || this.item != null && !this.item.isEmpty();
	}

	@Override
	public void draw(HudFrame frame) {
		Canvas canvas = frame.canvas();
		float width = this.size(frame).width();
		this.look.drawBehind(canvas, 0, 0, width, HEIGHT);
		float x = EDGE;
		if (this.found == this) {
			canvas.icon(Icon.CUBE, x + ITEM / 2f, HEIGHT / 2, 13, Palette.PURPLE_LIGHT);
			x += ITEM + 5;
		} else if (this.hasPicture()) {
			canvas.move(x, (HEIGHT - ITEM) / 2);
			canvas.graphics().item(this.item, 0, 0);
			canvas.moveBack();
			x += ITEM + 5;
		}
		boolean two = !this.below.getString().isEmpty();
		this.look.draw(canvas, this.title, x, HEIGHT / 2 - (two ? 4.75f : 0), this.look.text.now());
		if (two) {
			this.look.draw(canvas, this.below, x, HEIGHT / 2 + 5, this.belowColor);
		}
		int stage = this.progress.on() && this.game.gameMode != null ? this.game.gameMode.getDestroyStage() : -1;
		if (stage >= 0 && this.found instanceof BlockState) {
			canvas.box(4, HEIGHT - 2.5f, (width - 8) * (stage + 1) / 10f, 1.5f, 0.75f, this.look.label.now());
		}
	}
}
