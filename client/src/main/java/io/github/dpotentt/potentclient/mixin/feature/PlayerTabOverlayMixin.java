package io.github.dpotentt.potentclient.mixin.feature;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import io.github.dpotentt.potentclient.feature.Features;
import io.github.dpotentt.potentclient.features.TabList;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The list of players. */
@Mixin(PlayerTabOverlay.class)
abstract class PlayerTabOverlayMixin {
	/** The room for the connection, behind the name. */
	@ModifyConstant(method = "extractContents", constant = @Constant(intValue = 13))
	private int potentClient$roomForPing(int room) {
		return Features.TAB_LIST.isOn() ? room + TabList.WIDER : room;
	}

	@Inject(method = "extractPingIcon", at = @At("HEAD"), cancellable = true)
	private void potentClient$ping(GuiGraphicsExtractor graphics, int width, int x, int y, PlayerInfo player, CallbackInfo info) {
		if (Features.TAB_LIST.isOn()) {
			Features.TAB_LIST.drawPing(graphics, x + width, y, player.getLatency());
			info.cancel();
		}
	}

	@ModifyReturnValue(method = "getNameForDisplay", at = @At("RETURN"))
	private Component potentClient$flask(Component name, PlayerInfo player) {
		return Features.NAME_TAGS.isOn() ? Features.NAME_TAGS.inList(player.getProfile().id(), name) : name;
	}
}
