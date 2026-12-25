package io.github.dpotentt.potentclient.gametest.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.server.IntegratedServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Only in tests, the server waits until the game has drawn its picture. If the player leaves the world, the game waits for the server as
 * well, to let other players go first, and nobody goes on. In the tests, there are none. (Fabric's library for tests has this from 26.3 on.)
 */
@Mixin(IntegratedServer.class)
abstract class IntegratedServerMixin {
	@WrapOperation(method = "halt", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/server/IntegratedServer;executeBlocking(Ljava/lang/Runnable;)V"))
	private void doNotWait(IntegratedServer server, Runnable letOthersGo, Operation<Void> wait) {
	}
}
