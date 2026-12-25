//? file >=26.4
package io.github.dpotentt.potentclient.flight.mixin;

import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import io.github.dpotentt.potentclient.flight.Hidden;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
abstract class LevelRendererMixin {
	@Inject(method = "render", at = @At("RETURN"))
	private void afterWorld(GraphicsResourceAllocator resources, boolean outline, CameraRenderState camera, GpuBufferSlice fog, boolean consistentDepth,
			CallbackInfo info) {
		Minecraft game = Minecraft.getInstance();
		Hidden.afterWorld((LevelRenderer) (Object) this, camera, game.level, game.gameRenderer.mainRenderTarget());
	}
}
