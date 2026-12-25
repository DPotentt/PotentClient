package io.github.dpotentt.potentclient.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import io.github.dpotentt.potentclient.terrain.BiomeColours;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Where there is only one biome around, its colours don't have to be mixed. The game's own loop stays, with everything that
 * other mods may have done to it, but has less to do.
 */
@Mixin(ClientLevel.class)
abstract class ClientLevelMixin {
	@WrapOperation(method = "calculateBlockTint", at = @At(value = "INVOKE", ordinal = 1,
			target = "Lnet/minecraft/client/multiplayer/ClientLevel;getBiome(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/core/Holder;"))
	private Holder<Biome> lookOnce(ClientLevel level, BlockPos place, Operation<Holder<Biome>> original, @Local(argsOnly = true) BlockPos center,
			@Local(ordinal = 0) int distance, @Share("only") LocalRef<Holder<Biome>> only, @Share("looked") LocalBooleanRef looked) {
		if (!looked.get()) {
			looked.set(true);
			only.set(BiomeColours.only(level, center, distance));
		}
		Holder<Biome> biome = only.get();
		return biome == null ? original.call(level, place) : biome;
	}

	@WrapOperation(method = "calculateBlockTint", at = @At(value = "INVOKE", ordinal = 1,
			target = "Lnet/minecraft/world/level/ColorResolver;getColor(Lnet/minecraft/world/level/biome/Biome;DD)I"))
	private int calculateOnce(ColorResolver resolver, Biome biome, double x, double z, Operation<Integer> original,
			@Share("only") LocalRef<Holder<Biome>> only, @Share("colour") LocalIntRef colour) {
		// Real colours are never 0, because they aren't transparent.
		if (colour.get() != 0) {
			return colour.get();
		}
		int found = original.call(resolver, biome, x, z);
		if (only.get() != null && BiomeColours.isEven(resolver, biome)) {
			colour.set(found);
		}
		return found;
	}
}
