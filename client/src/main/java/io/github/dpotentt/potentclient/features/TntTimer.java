package io.github.dpotentt.potentclient.features;

import io.github.dpotentt.potentclient.feature.Feature;
import io.github.dpotentt.potentclient.feature.Option;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import java.util.Locale;
import net.minecraft.client.renderer.entity.state.TntRenderState;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.phys.Vec3;

/** How long it takes until the TNT explodes, above it. */
public final class TntTimer extends Feature {
	private static final double FARTHEST = 64 * 64;

	private final Option.Switch colored = this.options.onOff("timer_colored", true);

	public TntTimer() {
		super("tnt_timer", Group.WORLD, Icon.BOMB, false);
	}

	public void write(TntRenderState state, float height) {
		float seconds = state.fuseRemainingInTicks / 20;
		if (seconds < 0 || state.distanceToCameraSq > FARTHEST) {
			return;
		}
		MutableComponent text = Component.literal(String.format(Locale.ROOT, "%.1f", seconds));
		if (this.colored.on()) {
			int color = seconds > 2 ? Palette.mix(0xFFFACC15, 0xFF4ADE80, Math.min((seconds - 2) / 2, 1)) : Palette.mix(0xFFF87171, 0xFFFACC15, seconds / 2);
			text.withColor(color & 0xFFFFFF);
		}
		state.nameTag = text;
		state.nameTagAttachment = new Vec3(0, height, 0);
	}
}
