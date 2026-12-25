package io.github.dpotentt.potentclient.hud.elements;

import io.github.dpotentt.potentclient.modules.Happenings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Util;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/** What happened since the player has begun to hit something (see MultiPlayerGameModeMixin). */
public final class Fight {
	/** After that many milliseconds without a hit, the fight is over. */
	private static final int OVER = 3000;
	private static @Nullable LivingEntity target;
	private static long lastHit;
	private static boolean waiting;
	private static int hits;
	private static double distance;

	private Fight() {
	}

	public static void attack(Entity entity) {
		Happenings.happened("swing");
		Minecraft game = Minecraft.getInstance();
		LocalPlayer player = game.player;
		if (player == null) {
			return;
		}
		Vec3 eye = player.getEyePosition();
		distance = game.hitResult instanceof EntityHitResult hit ? hit.getLocation().distanceTo(eye) : entity.position().distanceTo(eye);
		if (entity instanceof LivingEntity living) {
			if (living != target) {
				hits = 0;
			}
			target = living;
			waiting = living.hurtTime == 0;
		}
		lastHit = Util.getMillis();
	}

	/** A hit only counts when the server has said that it hurt. */
	static void tick(LocalPlayer player) {
		if (player.hurtTime > 0 && player.hurtTime == player.hurtDuration - 1) {
			hits = 0;
		}
		if (waiting && target != null && target.hurtTime > 0) {
			waiting = false;
			hits++;
			Happenings.hit(target);
		}
	}

	private static boolean isOver() {
		return lastHit == 0 || Util.getMillis() - lastHit > OVER;
	}

	public static int hits() {
		return isOver() ? 0 : hits;
	}

	/** @return how far away the last hit was, or -1 if that is long ago */
	public static double distance() {
		return isOver() ? -1 : distance;
	}
}
