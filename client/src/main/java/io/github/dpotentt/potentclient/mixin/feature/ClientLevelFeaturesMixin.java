package io.github.dpotentt.potentclient.mixin.feature;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
//? if <=1.21.11
//- import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
//- import io.github.dpotentt.potentclient.feature.Features;
//? end
import io.github.dpotentt.potentclient.features.ParticleStyle;
import io.github.dpotentt.potentclient.features.Particles;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
//? if <=1.21.11
//- import org.spongepowered.asm.mixin.injection.At;
//? end

/** What flies away from blocks, and how the world counts the time. */
@Mixin(ClientLevel.class)
abstract class ClientLevelFeaturesMixin {
	@WrapMethod(method = "addDestroyBlockEffect")
	private void potentClient$broken(BlockPos pos, BlockState state, Operation<Void> original) {
		ParticleStyle.pieces(Particles.BREAKING, () -> original.call(pos, state));
	}

	//? if >=26.3
	@WrapMethod(method = "addBreakingParticles")
	private void potentClient$mined(BlockPos pos, Direction side, BlockState state, Operation<Void> original) {
		ParticleStyle.pieces(Particles.MINING, () -> original.call(pos, side, state));
	}
	//? else
	//- @WrapMethod(method = "addBreakingBlockEffect")
	//- private void potentClient$mined(BlockPos pos, Direction side, Operation<Void> original) {
	//- 	ParticleStyle.pieces(Particles.MINING, () -> original.call(pos, side));
	//- }
	//? end

	//? if <=1.21.11
	//- /** The next moment comes after the real one, and not after the one that is shown. */
	//- @WrapOperation(method = "tickTime", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientLevel$ClientLevelData;getDayTime()J"))
	//- private long potentClient$realTime(ClientLevel.ClientLevelData data, Operation<Long> original) {
	//- 	return Features.SKY_TIME.real(() -> original.call(data));
	//- }
	//? end
}
