package io.github.dpotentt.potentclient.mixin.feature;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import io.github.dpotentt.potentclient.modules.Looks;
import io.github.dpotentt.potentclient.modules.WorldLook;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ColorResolver;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The colours of water, grass and leaves. */
@Mixin(ClientLevel.class)
abstract class PlantColoursMixin {
	@ModifyReturnValue(method = "getBlockTint", at = @At("RETURN"))
	private int potentClient$colour(int color, BlockPos place, ColorResolver kind) {
		return Looks.plants() ? WorldLook.plant(kind, color) : color;
	}
}
