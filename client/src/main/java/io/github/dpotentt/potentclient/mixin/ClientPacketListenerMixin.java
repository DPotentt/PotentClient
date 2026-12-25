package io.github.dpotentt.potentclient.mixin;

import io.github.dpotentt.potentclient.terrain.Mesher;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.common.ClientboundUpdateTagsPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The place where the server says which blocks belong together. */
@Mixin(ClientPacketListener.class)
abstract class ClientPacketListenerMixin {
	@Inject(method = "handleUpdateTags", at = @At("TAIL"))
	private void forgetTags(ClientboundUpdateTagsPacket packet, CallbackInfo info) {
		Mesher.forgetTags();
	}
}
