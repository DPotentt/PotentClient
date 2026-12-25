package io.github.dpotentt.potentclient.mixin.world;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.commands.RenderPass;
import io.github.dpotentt.potentclient.drawing.Unseen;
import net.minecraft.client.renderer.SkyRenderer;
import net.minecraft.client.renderer.state.level.SkyRenderState;
import net.minecraft.world.level.MoonPhase;
import org.joml.Vector4f;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

//? file >=26.4
/** Leaves out what can't be seen of the sky. */
@Mixin(SkyRenderer.class)
abstract class SkyRendererMixin {
	@Unique
	private @Nullable SkyRenderState potent$sky;

	@Inject(method = "render", at = @At("HEAD"))
	private void remember(SkyRenderState sky, RenderPass pass, Vector4f fogColor, CallbackInfo info) {
		this.potent$sky = sky;
	}

	@WrapWithCondition(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/SkyRenderer;renderSkyOccluder("
			+ "Lcom/mojang/renderpearl/api/commands/RenderPass;Lorg/joml/Vector4f;)V"))
	private boolean isCoverNeeded(SkyRenderer renderer, RenderPass pass, Vector4f fogColor, @Local(argsOnly = true) SkyRenderState sky) {
		return Unseen.isCoverNeeded(sky);
	}

	@WrapWithCondition(method = "renderSunMoonAndStars", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/SkyRenderer;renderSun("
			+ "Lcom/mojang/renderpearl/api/commands/RenderPass;FLcom/mojang/blaze3d/vertex/PoseStack;)V"))
	private boolean isSunNeeded(SkyRenderer renderer, RenderPass pass, float rainBrightness, PoseStack pose) {
		return this.potent$sky == null || Unseen.isSunNeeded(this.potent$sky);
	}

	@WrapWithCondition(method = "renderSunMoonAndStars", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/SkyRenderer;renderMoon("
			+ "Lcom/mojang/renderpearl/api/commands/RenderPass;Lnet/minecraft/world/level/MoonPhase;FLcom/mojang/blaze3d/vertex/PoseStack;)V"))
	private boolean isMoonNeeded(SkyRenderer renderer, RenderPass pass, MoonPhase phase, float rainBrightness, PoseStack pose) {
		return this.potent$sky == null || Unseen.isMoonNeeded(this.potent$sky);
	}
}
