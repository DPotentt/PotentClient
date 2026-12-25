package io.github.dpotentt.potentclient.mixin.feature;

import io.github.dpotentt.potentclient.feature.Features;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** The lines around the block that the player looks at. */
@Mixin(LevelRenderer.class)
abstract class BlockOutlineMixin {
	@ModifyVariable(method = "submitHitOutline", at = @At("HEAD"), argsOnly = true)
	private int potentClient$color(int color) {
		return Features.BLOCK_OUTLINE.isOn() ? Features.BLOCK_OUTLINE.color() : color;
	}

	@ModifyVariable(method = "submitHitOutline", at = @At("HEAD"), argsOnly = true)
	private float potentClient$width(float width) {
		return Features.BLOCK_OUTLINE.isOn() ? Features.BLOCK_OUTLINE.width(width) : width;
	}
}
