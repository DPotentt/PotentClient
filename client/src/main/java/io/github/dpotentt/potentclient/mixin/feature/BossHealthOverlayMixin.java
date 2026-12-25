package io.github.dpotentt.potentclient.mixin.feature;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.github.dpotentt.potentclient.feature.Features;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.BossHealthOverlay;
import org.spongepowered.asm.mixin.Mixin;

/** The bars of the bosses in another size, or not at all. */
@Mixin(BossHealthOverlay.class)
abstract class BossHealthOverlayMixin {
	@WrapMethod(method = "extractRenderState")
	private void potentClient$bars(GuiGraphicsExtractor graphics, Operation<Void> bars) {
		if (Features.DEBUG_SCREEN.hidesBossBars()) {
			return;
		}
		if (Features.BOSS_BARS.isOn()) {
			Features.BOSS_BARS.draw(graphics, () -> bars.call(graphics));
		} else {
			bars.call(graphics);
		}
	}
}
