package io.github.dpotentt.potentclient.mixin.feature;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import io.github.dpotentt.potentclient.modules.Looks;
import io.github.dpotentt.potentclient.modules.WorldLook;
import net.minecraft.world.attribute.EnvironmentAttribute;
import net.minecraft.world.attribute.EnvironmentAttributeProbe;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** How the sky and the light look where the player is. */
@Mixin(EnvironmentAttributeProbe.class)
abstract class SkyColoursMixin {
	@ModifyReturnValue(method = "getValue", at = @At("RETURN"))
	private Object potentClient$colour(Object value, EnvironmentAttribute<?> asked, float partialTicks) {
		return Looks.world() ? WorldLook.change(asked, value) : value;
	}
}
