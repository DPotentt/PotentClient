package io.github.dpotentt.potentclient.mixin.feature;

import io.github.dpotentt.potentclient.feature.Features;
import io.github.dpotentt.potentclient.modules.Happenings;
import io.github.dpotentt.potentclient.modules.Modules;
import java.util.List;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Called for every message in the chat. */
@Mixin(ChatComponent.class)
abstract class ChatComponentMixin {
	@Shadow
	@Final
	private List<GuiMessage> allMessages;

	@Shadow
	private void refreshTrimmedMessages() {
	}

	//? if >=26.1
	@ModifyVariable(method = "addMessage(Lnet/minecraft/network/chat/Component;Lnet/minecraft/network/chat/MessageSignature;Lnet/minecraft/client/multiplayer/chat/GuiMessageSource;Lnet/minecraft/client/multiplayer/chat/GuiMessageTag;)V",
			at = @At("HEAD"), argsOnly = true)
	//? else
	//- @ModifyVariable(method = "addMessage(Lnet/minecraft/network/chat/Component;Lnet/minecraft/network/chat/MessageSignature;Lnet/minecraft/client/GuiMessageTag;)V",
	//- 		at = @At("HEAD"), argsOnly = true)
	//? end
	private Component potentClient$message(Component message) {
		if (!Modules.isEmpty()) {
			Happenings.message(message.getString());
		}
		if (!Features.CHAT.isOn()) {
			return message;
		}
		if (Features.CHAT.repeats(message, this.allMessages.isEmpty() ? null : this.allMessages.getFirst().content())) {
			this.allMessages.removeFirst();
			this.refreshTrimmedMessages();
		}
		return Features.CHAT.dress(message);
	}

	@ModifyConstant(method = {"addMessageToDisplayQueue", "addMessageToQueue"}, constant = @Constant(intValue = 100))
	private int potentClient$history(int most) {
		return Features.CHAT.isOn() ? Math.max(most, Features.CHAT.history()) : most;
	}
}
