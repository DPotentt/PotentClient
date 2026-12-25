package io.github.dpotentt.potentclient.features;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.dpotentt.potentclient.feature.Feature;
import io.github.dpotentt.potentclient.feature.Option;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import org.jspecify.annotations.Nullable;

/** Looks around without turning the player. */
public final class FreeLook extends Feature {
	/** The game turns the player by this many degrees for each step of the mouse. */
	private static final float STEP = 0.15f;

	private final KeyMapping key = this.key("free_look", InputConstants.KEY_LALT);
	private final Option.Choice<How> how = this.options.choice("key_how", How.HOLD);
	private final Option.Switch behind = this.options.onOff("look_behind", true);
	private final Option.Switch flipped = this.options.onOff("look_flipped", false);

	private boolean locked;
	private boolean active;
	private float yaw;
	private float pitch;
	/** The view that the player had before, if this has changed it. */
	private @Nullable CameraType before;

	public FreeLook() {
		super("free_look", Group.PLAYING, Icon.EYE, false);
	}

	@Override
	protected void checkKeys(Minecraft game) {
		while (this.key.consumeClick()) {
			this.locked = !this.locked && this.isOn() && this.how.get() == How.TOGGLE;
		}
	}

	/** Called for every picture, before the camera is turned. @return whether it has its own direction */
	public boolean isActive(Entity entity) {
		Minecraft game = Minecraft.getInstance();
		boolean wanted = this.isOn() && entity == game.player && game.gui.screen() == null
				&& (this.how.get() == How.TOGGLE ? this.locked : this.key.isDown());
		if (wanted != this.active) {
			this.active = wanted;
			if (wanted) {
				this.yaw = entity.getYRot();
				this.pitch = entity.getXRot();
				if (this.behind.on() && game.options.getCameraType().isFirstPerson()) {
					this.before = game.options.getCameraType();
					game.options.setCameraType(CameraType.THIRD_PERSON_BACK);
				}
			} else if (this.before != null) {
				game.options.setCameraType(this.before);
				this.before = null;
			}
		}
		return wanted;
	}

	/** Whether the mouse moves the camera instead of the player. */
	public boolean hasTheMouse() {
		return this.active;
	}

	public void turn(double x, double y) {
		this.yaw += (float) x * STEP;
		this.pitch = Math.clamp(this.pitch + (float) (this.flipped.on() ? -y : y) * STEP, -90, 90);
	}

	public float yaw() {
		return this.yaw;
	}

	public float pitch() {
		return this.pitch;
	}
}
