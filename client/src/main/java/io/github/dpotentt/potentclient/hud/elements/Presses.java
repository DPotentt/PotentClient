package io.github.dpotentt.potentclient.hud.elements;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayDeque;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Util;

/** Counts how often the player attacks and uses in a second. The game says it when a key or a mouse button goes down (see KeyMappingMixin). */
public final class Presses {
	private static final int SECOND = 1000;
	public static final Presses ATTACK = new Presses();
	public static final Presses USE = new Presses();

	private final ArrayDeque<Long> times = new ArrayDeque<>();

	private Presses() {
	}

	public static void down(InputConstants.Key key) {
		Minecraft game = Minecraft.getInstance();
		if (game.options == null || game.gui.screen() != null) {
			return;
		}
		ATTACK.add(game.options.keyAttack, key);
		USE.add(game.options.keyUse, key);
	}

	private void add(KeyMapping mapping, InputConstants.Key key) {
		if (mapping.key.equals(key)) {
			this.forgetOld();
			this.times.addLast(Util.getMillis());
		}
	}

	private void forgetOld() {
		long now = Util.getMillis();
		while (!this.times.isEmpty() && now - this.times.peekFirst() >= SECOND) {
			this.times.removeFirst();
		}
	}

	public int perSecond() {
		this.forgetOld();
		return this.times.size();
	}
}
