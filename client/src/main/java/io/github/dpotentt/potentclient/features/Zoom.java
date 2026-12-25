package io.github.dpotentt.potentclient.features;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.dpotentt.potentclient.feature.Feature;
import io.github.dpotentt.potentclient.feature.Option;
import io.github.dpotentt.potentclient.feature.Options;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Util;

/** Brings what is far away closer. */
public final class Zoom extends Feature {
	private static final float MOST = 50;
	/** How long most of the way takes, in milliseconds. */
	private static final float SPEED = 45;

	private final KeyMapping key = this.key("zoom", InputConstants.KEY_C);
	private final Option.Choice<How> how = this.options.choice("key_how", How.HOLD);
	private final Option.Range strength = this.options.number("zoom_strength", 4, 1.5f, 20, 0.5f, Options::times);
	private final Option.Switch wheel = this.options.onOff("zoom_wheel", true);
	private final Option.Switch smooth = this.options.onOff("zoom_smooth", true);
	private final Option.Switch slower = this.options.onOff("zoom_slower", true);
	private final Option.Switch film = this.options.onOff("zoom_film", false);

	private boolean locked;
	/** What the mouse wheel has added. */
	private float extra = 1;
	private float now = 1;
	private long at;

	public Zoom() {
		super("zoom", Group.PLAYING, Icon.SEARCH, true);
	}

	@Override
	protected void checkKeys(Minecraft game) {
		while (this.key.consumeClick()) {
			this.locked = !this.locked && this.isOn() && this.how.get() == How.TOGGLE;
		}
	}

	private boolean isWanted() {
		Minecraft game = Minecraft.getInstance();
		return this.isOn() && game.player != null && game.gui.screen() == null && (this.how.get() == How.TOGGLE ? this.locked : this.key.isDown());
	}

	/** @return how many times closer everything is in this moment */
	private float factor() {
		boolean wanted = this.isWanted();
		if (!wanted) {
			this.extra = 1;
			if (this.now == 1) {
				return 1;
			}
		}
		float to = wanted ? Math.clamp(this.strength.get() * this.extra, 1, MOST) : 1;
		long time = Util.getMillis();
		if (!this.smooth.on()) {
			this.now = to;
		} else if (time != this.at) {
			// In steps of the same proportion, because that is what looks even.
			double part = 1 - Math.exp(-Math.min(time - this.at, 100) / SPEED);
			this.now = (float) (this.now * Math.pow(to / this.now, part));
			if (Math.abs(this.now / to - 1) < 0.002f) {
				this.now = to;
			}
		}
		this.at = time;
		return this.now;
	}

	/** @param angle how much can be seen, from the bottom to the top, in degrees */
	public float narrow(float angle) {
		float factor = this.factor();
		return factor == 1 ? angle : (float) Math.toDegrees(2 * Math.atan(Math.tan(Math.toRadians(angle) / 2) / factor));
	}

	/** @return how much of a movement of the mouse is left */
	public double slowed() {
		return this.slower.on() ? 1 / this.factor() : 1;
	}

	public boolean isLikeAFilm() {
		return this.film.on() && this.isWanted();
	}

	/** @return whether the mouse wheel has been used up */
	public boolean scroll(double by) {
		if (by == 0 || !this.wheel.on() || !this.isWanted()) {
			return false;
		}
		float strength = this.strength.get();
		this.extra = Math.clamp(this.extra * (float) Math.pow(1.25, Math.signum(by)), 1.1f / strength, MOST / strength);
		return true;
	}
}
