package io.github.dpotentt.potentclient.modules;

import io.github.dpotentt.potentclient.features.Sky;
import io.github.dpotentt.potentclient.feature.Features;
import io.github.dpotentt.potentclient.hud.elements.Fight;
import io.github.dpotentt.potentclient.hud.elements.Presses;
import java.time.LocalTime;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.ToDoubleFunction;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import org.jspecify.annotations.Nullable;

/**
 * What a module can know. The list for the AI is in shared/src/modules/pieces.json. Everything here is about the player or what the game shows
 * them anyway; there is nothing about where other players are.
 */
final class Values {
	/** For effects without an end, and for what has never happened. */
	static final double FOREVER = 999_999;
	private static final Minecraft GAME = Minecraft.getInstance();

	private Values() {
	}

	private static Node player(double without, ToDoubleFunction<LocalPlayer> ask) {
		return Node.number(() -> GAME.player == null || GAME.level == null ? without : ask.applyAsDouble(GAME.player));
	}

	private static Node whether(Predicate<LocalPlayer> ask) {
		return Node.bool(() -> GAME.player != null && GAME.level != null && ask.test(GAME.player));
	}

	private static Node words(Function<LocalPlayer, String> ask) {
		return Node.text(() -> GAME.player == null || GAME.level == null ? "" : ask.apply(GAME.player));
	}

	/** @return nothing if there is no such value */
	static @Nullable Node find(String name) {
		return switch (name) {
			case "clock_hour" -> Node.number(() -> LocalTime.now().getHour());
			case "clock_minute" -> Node.number(() -> LocalTime.now().getMinute());
			case "clock_second" -> Node.number(() -> LocalTime.now().getSecond());
			case "playtime" -> Node.number(Happenings::playtime);
			case "fps" -> Node.number(GAME::getFps);
			case "ping" -> player(0, player -> {
				PlayerInfo info = player.connection.getPlayerInfo(player.getUUID());
				return info == null ? 0 : info.getLatency();
			});
			case "memory" -> Node.number(() -> {
				Runtime java = Runtime.getRuntime();
				return (java.totalMemory() - java.freeMemory()) * 100.0 / java.maxMemory();
			});
			case "server" -> words(player -> server());
			case "singleplayer" -> whether(player -> GAME.getCurrentServer() == null);
			case "players_online" -> player(0, player -> player.connection.getOnlinePlayers().size());
			case "player_name" -> Node.text(() -> GAME.getUser().getName());
			case "game_mode" -> words(player -> GAME.gameMode == null ? "" : GAME.gameMode.getPlayerMode().getName());
			case "screen_width" -> Node.number(() -> GAME.getWindow().getGuiScaledWidth());
			case "screen_height" -> Node.number(() -> GAME.getWindow().getGuiScaledHeight());
			case "screen_open" -> Node.bool(() -> GAME.gui.screen() != null);
			case "first_person" -> Node.bool(() -> GAME.options.getCameraType().isFirstPerson());
			case "health" -> player(20, LocalPlayer::getHealth);
			case "max_health" -> player(20, LocalPlayer::getMaxHealth);
			case "absorption" -> player(0, LocalPlayer::getAbsorptionAmount);
			case "food" -> player(20, player -> player.getFoodData().getFoodLevel());
			case "saturation" -> player(0, player -> player.getFoodData().getSaturationLevel());
			case "armor" -> player(0, LocalPlayer::getArmorValue);
			case "air" -> player(1, player -> Math.clamp((double) player.getAirSupply() / player.getMaxAirSupply(), 0, 1));
			case "level" -> player(0, player -> player.experienceLevel);
			case "xp" -> player(0, player -> player.experienceProgress);
			case "x" -> player(0, LocalPlayer::getX);
			case "y" -> player(0, LocalPlayer::getY);
			case "z" -> player(0, LocalPlayer::getZ);
			case "yaw" -> player(0, player -> Mth.wrapDegrees(player.getYRot()));
			case "pitch" -> player(0, LocalPlayer::getXRot);
			case "direction" -> words(player -> player.getDirection().getName());
			case "speed" -> player(0, player -> Math.hypot(player.getX() - player.xo, player.getZ() - player.zo) * 20);
			case "vertical_speed" -> player(0, player -> (player.getY() - player.yo) * 20);
			case "fall_distance" -> player(0, player -> player.fallDistance);
			default -> whetherOr(name);
		};
	}

	private static @Nullable Node whetherOr(String name) {
		return switch (name) {
			case "on_ground" -> whether(LocalPlayer::onGround);
			case "sneaking" -> whether(LocalPlayer::isShiftKeyDown);
			case "sprinting" -> whether(LocalPlayer::isSprinting);
			case "swimming" -> whether(LocalPlayer::isSwimming);
			case "flying" -> whether(player -> player.getAbilities().flying);
			case "gliding" -> whether(LocalPlayer::isFallFlying);
			case "in_water" -> whether(LocalPlayer::isInWater);
			case "in_lava" -> whether(LocalPlayer::isInLava);
			case "on_fire" -> whether(LocalPlayer::isOnFire);
			case "riding" -> whether(LocalPlayer::isPassenger);
			case "sleeping" -> whether(LocalPlayer::isSleeping);
			case "blocking" -> whether(LocalPlayer::isBlocking);
			case "using_item" -> whether(LocalPlayer::isUsingItem);
			case "dead" -> whether(LocalPlayer::isDeadOrDying);
			case "attack_charge" -> player(1, player -> player.getAttackStrengthScale(0));
			case "held" -> words(player -> id(player.getMainHandItem()));
			case "held_name" -> words(player -> name(player.getMainHandItem()));
			case "held_count" -> player(0, player -> player.getMainHandItem().getCount());
			case "held_durability" -> player(1, player -> durability(player.getMainHandItem()));
			case "held_enchanted" -> whether(player -> player.getMainHandItem().hasFoil());
			case "offhand" -> words(player -> id(player.getOffhandItem()));
			case "offhand_name" -> words(player -> name(player.getOffhandItem()));
			case "offhand_count" -> player(0, player -> player.getOffhandItem().getCount());
			case "slot" -> player(1, player -> player.getInventory().getSelectedSlot() + 1);
			case "dimension" -> words(player -> dimension());
			case "biome" -> words(player -> GAME.level.getBiome(player.blockPosition()).unwrapKey().map(key -> plain(key.identifier())).orElse(""));
			case "world_time" -> player(12, player -> (worldTime() / 1000.0 + 6) % 24);
			case "day" -> player(0, player -> worldTime() / 24000);
			case "raining" -> whether(player -> GAME.level.isRaining());
			case "thundering" -> whether(player -> GAME.level.isThundering());
			case "light" -> player(15, player -> GAME.level.getMaxLocalRawBrightness(player.blockPosition()));
			case "combo" -> Node.number(Fight::hits);
			case "reach" -> Node.number(() -> Math.max(0, Fight.distance()));
			case "hits" -> Node.number(() -> Happenings.count("hit"));
			case "crits" -> Node.number(() -> Happenings.count("crit"));
			case "kills" -> Node.number(() -> Happenings.count("kill"));
			case "deaths" -> Node.number(() -> Happenings.count("death"));
			case "clicks_left" -> Node.number(Presses.ATTACK::perSecond);
			case "clicks_right" -> Node.number(Presses.USE::perSecond);
			case "target" -> words(player -> GAME.hitResult instanceof EntityHitResult hit && !hit.getEntity().isInvisible()
					? hit.getEntity().getDisplayName().getString() : "");
			case "target_block" -> words(player -> {
				if (!(GAME.hitResult instanceof BlockHitResult hit)) {
					return "";
				}
				BlockState state = GAME.level.getBlockState(hit.getBlockPos());
				return state.isAir() ? "" : plain(BuiltInRegistries.BLOCK.getKey(state.getBlock()));
			});
			case "event_amount" -> Node.number(Happenings::amount);
			case "event_text" -> Node.text(Happenings::words);
			default -> null;
		};
	}

	static String server() {
		ServerData server = GAME.getCurrentServer();
		return server == null ? "singleplayer" : server.ip;
	}

	static String dimension() {
		return GAME.level == null ? "" : plain(GAME.level.dimension().identifier());
	}

	/** The time that it really is there, whatever {@link Sky} shows. */
	private static long worldTime() {
		return Features.SKY_TIME.real(() -> GAME.level.getOverworldClockTime());
	}

	/** Without the name of the game in front, because nobody says it. */
	static String plain(Identifier id) {
		return id.getNamespace().equals("minecraft") ? id.getPath() : id.toString();
	}

	static String id(ItemStack item) {
		return item.isEmpty() ? "" : plain(BuiltInRegistries.ITEM.getKey(item.getItem()));
	}

	private static String name(ItemStack item) {
		return item.isEmpty() ? "" : item.getHoverName().getString();
	}

	static double durability(ItemStack item) {
		return item.isDamageableItem() ? 1 - (double) item.getDamageValue() / item.getMaxDamage() : 1;
	}

	static ItemStack worn(String place) {
		EquipmentSlot slot = switch (place) {
			case "head" -> EquipmentSlot.HEAD;
			case "chest" -> EquipmentSlot.CHEST;
			case "legs" -> EquipmentSlot.LEGS;
			case "feet" -> EquipmentSlot.FEET;
			default -> null;
		};
		return GAME.player == null || slot == null ? ItemStack.EMPTY : GAME.player.getItemBySlot(slot);
	}

	/** @param number from 1 to 9 */
	static ItemStack slot(int number) {
		return GAME.player == null || number < 1 || number > 9 ? ItemStack.EMPTY : GAME.player.getInventory().getItem(number - 1);
	}

	static int count(String id) {
		if (GAME.player == null) {
			return 0;
		}
		Inventory inventory = GAME.player.getInventory();
		String wanted = id.startsWith("minecraft:") ? id.substring(10) : id;
		int count = 0;
		for (int i = 0; i < inventory.getContainerSize(); i++) {
			ItemStack item = inventory.getItem(i);
			if (!item.isEmpty() && id(item).equals(wanted)) {
				count += item.getCount();
			}
		}
		return count;
	}

	private static @Nullable MobEffectInstance active(String id) {
		if (GAME.player == null) {
			return null;
		}
		String wanted = id.startsWith("minecraft:") ? id.substring(10) : id;
		for (MobEffectInstance effect : GAME.player.getActiveEffects()) {
			Identifier found = BuiltInRegistries.MOB_EFFECT.getKey(effect.getEffect().value());
			if (found != null && plain(found).equals(wanted)) {
				return effect;
			}
		}
		return null;
	}

	static double effect(String id) {
		MobEffectInstance effect = active(id);
		return effect == null ? 0 : effect.isInfiniteDuration() ? FOREVER : effect.getDuration() / 20.0;
	}

	static int effectLevel(String id) {
		MobEffectInstance effect = active(id);
		return effect == null ? 0 : effect.getAmplifier() + 1;
	}
}
