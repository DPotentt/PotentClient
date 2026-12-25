package io.github.dpotentt.potentclient.modules;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Util;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.jspecify.annotations.Nullable;

/** Notices what happens in the game and tells the modules. Nothing is looked at while there are none. */
public final class Happenings {
	/** Somebody who dies so many milliseconds after the player's hit died of it. */
	private static final int KILL = 5000;

	private static final Map<String, Long> LAST = new HashMap<>();
	private static final Map<String, Integer> COUNTS = new HashMap<>();
	private static double amount;
	private static String words = "";
	private static @Nullable Object connection;
	private static long joined;

	private static @Nullable LivingEntity victim;
	private static long hitAt;

	private static float health;
	private static boolean alive;
	private static boolean onGround;
	private static boolean sneaking;
	private static boolean sprinting;
	private static int level;
	private static String held = "";
	private static String dimension = "";

	private Happenings() {
	}

	static double since(String event) {
		Long last = LAST.get(event);
		return last == null ? Values.FOREVER : (Util.getMillis() - last) / 1000.0;
	}

	static int count(String event) {
		return COUNTS.getOrDefault(event, 0);
	}

	static double amount() {
		return amount;
	}

	static String words() {
		return words;
	}

	static double playtime() {
		return connection == null ? 0 : (Util.getMillis() - joined) / 1000.0;
	}

	public static void happened(String event) {
		happened(event, 0, "");
	}

	private static void happened(String event, double howMuch, String what) {
		if (Modules.isEmpty()) {
			return;
		}
		LAST.put(event, Util.getMillis());
		COUNTS.merge(event, 1, Integer::sum);
		amount = howMuch;
		words = what;
		Modules.happened(event);
	}

	/** The player's hit has hurt somebody. */
	public static void hit(LivingEntity entity) {
		victim = entity;
		hitAt = Util.getMillis();
		happened("hit");
	}

	/** Whom the player has hit last, if that was just now. */
	static @Nullable Entity target() {
		return victim;
	}

	/** Particles that stay around somebody (see ParticleEngineMixin): the game shows a critical hit and a totem with them. */
	public static void surrounded(Entity entity, ParticleOptions particle) {
		LocalPlayer player = Minecraft.getInstance().player;
		if (particle.getType() == ParticleTypes.CRIT && entity != player && since("swing") < 1) {
			happened("crit");
		} else if (particle.getType() == ParticleTypes.TOTEM_OF_UNDYING && entity == player) {
			happened("totem");
		}
	}

	/** A message is shown in the chat (see ChatComponentMixin). */
	public static void message(String text) {
		if (!Modules.isEmpty() && !Modules.isQuiet()) {
			happened("chat", 0, text);
		}
	}

	/** Called 20 times a second while there is a world. */
	static void tick(LocalPlayer player) {
		if (connection != player.connection) {
			connection = player.connection;
			joined = Util.getMillis();
			COUNTS.clear();
			LAST.clear();
			remember(player);
			happened("join", 0, Values.server());
			return;
		}
		if (victim != null) {
			if (victim.isDeadOrDying()) {
				happened("kill");
				victim = null;
			} else if (victim.isRemoved() || Util.getMillis() - hitAt > KILL) {
				victim = null;
			}
		}
		float before = health;
		boolean wasAlive = alive;
		boolean wasOnGround = onGround;
		boolean wasSneaking = sneaking;
		boolean wasSprinting = sprinting;
		int levelBefore = level;
		String heldBefore = held;
		String dimensionBefore = dimension;
		remember(player);
		if (wasAlive != alive) {
			happened(alive ? "respawn" : "death");
		} else if (alive && health < before) {
			happened("hurt", before - health, "");
		} else if (alive && health > before) {
			happened("heal", health - before, "");
		}
		if (wasOnGround && !onGround && player.getY() > player.yo && !player.getAbilities().flying) {
			happened("jump");
		} else if (!wasOnGround && onGround) {
			happened("land");
		}
		if (sneaking && !wasSneaking) {
			happened("sneak");
		}
		if (sprinting && !wasSprinting) {
			happened("sprint");
		}
		if (level > levelBefore) {
			happened("level_up", level - levelBefore, "");
		}
		if (!held.equals(heldBefore)) {
			happened("item_change", 0, held);
		}
		if (!dimension.equals(dimensionBefore)) {
			happened("dimension", 0, dimension);
		}
	}

	private static void remember(LocalPlayer player) {
		health = player.getHealth();
		alive = !player.isDeadOrDying();
		onGround = player.onGround();
		sneaking = player.isShiftKeyDown();
		sprinting = player.isSprinting();
		level = player.experienceLevel;
		held = Values.id(player.getMainHandItem());
		dimension = Values.dimension();
	}
}
