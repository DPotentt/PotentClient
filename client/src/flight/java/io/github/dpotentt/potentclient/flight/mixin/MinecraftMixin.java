package io.github.dpotentt.potentclient.flight.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mojang.blaze3d.systems.TimerQuery;
import io.github.dpotentt.potentclient.flight.Flight;
import net.minecraft.client.Minecraft;
import net.minecraft.util.profiling.ProfilerFiller;
//? if <=26.1.2
//- import org.jspecify.annotations.Nullable;
//? end
//? if >=26.2
import org.spongepowered.asm.mixin.Final;
//? end
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tells the benchmark about every frame. */
@Mixin(Minecraft.class)
abstract class MinecraftMixin {
	//? if >=26.2
	@Shadow
	@Final
	private TimerQuery timerQuery;
	//? else
	//- @Shadow
	//- private TimerQuery.@Nullable FrameProfile currentFrameProfile;
	//? end

	//? if >=26.1
	@Inject(method = "renderFrame", at = @At("HEAD"))
	//? else
	//- // There is no method of its own for a frame.
	//- @Inject(method = "runTick", at = @At("HEAD"))
	//? end
	private void beforeFrame(CallbackInfo info) {
		//? if >=26.2
		long card = this.timerQuery.get();
		//? else
		//- long card = this.currentFrameProfile != null && this.currentFrameProfile.isDone() ? this.currentFrameProfile.get() : 0;
		//? end
		Flight.beforeFrame((Minecraft) (Object) this, card);
	}

	@ModifyReturnValue(method = "constructProfiler", at = @At("RETURN"))
	private ProfilerFiller listen(ProfilerFiller profiler) {
		return Flight.listen(profiler);
	}
}
