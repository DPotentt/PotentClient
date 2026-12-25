package io.github.dpotentt.potentclient.features;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.dpotentt.potentclient.feature.Feature;
import io.github.dpotentt.potentclient.feature.Option;
import io.github.dpotentt.potentclient.ui.Texts;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import org.jspecify.annotations.Nullable;

/** Keys that don't have to be held. Everything here only does what the player could do with the game's own keys. */
public final class Movement {
	private static final int NONE = InputConstants.UNKNOWN.getValue();

	private Movement() {
	}

	private static void say(Option.Switch wanted, String what, boolean on) {
		if (wanted.on()) {
			Say.above(Texts.of("say." + what + (on ? ".on" : ".off")));
		}
	}

	/** Always runs. */
	public static final class Sprint extends Feature {
		private final KeyMapping key = this.key("sprint", NONE);
		private final Option.Switch message = this.options.onOff("say_so", true);
		private boolean paused;

		public Sprint() {
			super("sprint", Group.PLAYING, Icon.RUN, false);
		}

		@Override
		protected void checkKeys(Minecraft game) {
			while (this.key.consumeClick()) {
				if (this.isOn()) {
					this.paused = !this.paused;
					say(this.message, "sprint", !this.paused);
				}
			}
		}

		@Override
		public void changed() {
			this.paused = false;
		}

		public boolean isWanted() {
			return this.isOn() && !this.paused;
		}
	}

	/** Goes on sneaking after a press, and while a menu is open. */
	public static final class Sneak extends Feature {
		private final KeyMapping key = this.key("sneak", NONE);
		private final Option.Switch menus = this.options.onOff("sneak_in_menus", true);
		private final Option.Switch ends = this.options.onOff("sneak_ends", true);
		private final Option.Switch message = this.options.onOff("say_so", true);
		private boolean locked;
		/** Whether the game's own key was held before the menu opened. */
		private boolean before;

		public Sneak() {
			super("sneak", Group.PLAYING, Icon.LAYERS, false);
		}

		private void lock(boolean on) {
			if (this.locked != on) {
				this.locked = on;
				say(this.message, "sneak", on);
			}
		}

		@Override
		protected void checkKeys(Minecraft game) {
			while (this.key.consumeClick()) {
				if (this.isOn()) {
					this.lock(!this.locked);
				}
			}
		}

		@Override
		public void changed() {
			if (!this.isOn()) {
				this.locked = false;
			}
		}

		/** @param held whether the game's own key is down */
		public boolean isWanted(boolean held) {
			if (!this.isOn()) {
				return held;
			}
			if (Minecraft.getInstance().gui.screen() != null) {
				return this.locked || this.menus.on() && this.before;
			}
			if (held && !this.before && this.ends.on()) {
				this.lock(false);
			}
			this.before = held;
			return held || this.locked;
		}
	}

	/** Walks on by itself. */
	public static final class Walk extends Feature {
		/** In the order of the game's keys. */
		public enum Way {
			FORWARD, BACK, LEFT, RIGHT
		}

		private final KeyMapping key = this.key("walk", NONE);
		private final Option.Choice<Way> way = this.options.choice("walk_way", Way.FORWARD);
		private final Option.Switch message = this.options.onOff("say_so", true);
		private @Nullable Object walker;

		public Walk() {
			super("walk", Group.PLAYING, Icon.ARROW, false);
		}

		@Override
		protected void checkKeys(Minecraft game) {
			while (this.key.consumeClick()) {
				if (this.isOn()) {
					this.walk(this.walker != game.player);
				}
			}
			boolean steers = game.options.keyUp.isDown() || game.options.keyDown.isDown();
			if (this.walker == game.player && steers) {
				this.walk(false);
			}
		}

		private void walk(boolean on) {
			// The next life and the next world begin with another player.
			this.walker = on ? Minecraft.getInstance().player : null;
			say(this.message, "walk", on);
		}

		@Override
		public void changed() {
			if (!this.isOn()) {
				this.walker = null;
			}
		}

		public boolean isWanted(Way way) {
			return this.walker != null && this.way.get() == way && this.walker == Minecraft.getInstance().player;
		}
	}
}
