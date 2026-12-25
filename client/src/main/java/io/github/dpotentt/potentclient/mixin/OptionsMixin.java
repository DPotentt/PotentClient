package io.github.dpotentt.potentclient.mixin;

import io.github.dpotentt.potentclient.OwnKeys;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Options;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Adds the mod's keys before the game reads the file with the keys that the player has chosen, and looks at them afterwards. */
@Mixin(Options.class)
abstract class OptionsMixin {
	@Shadow
	@Final
	@Mutable
	public KeyMapping[] keyMappings;

	@Inject(method = "load()V", at = @At("HEAD"))
	private void potentClient$keys(CallbackInfo info) {
		this.keyMappings = OwnKeys.addTo(this.keyMappings);
	}

	@Inject(method = "load()V", at = @At("RETURN"))
	private void potentClient$repairKeys(CallbackInfo info) {
		OwnKeys.repair(this.keyMappings);
	}
}
