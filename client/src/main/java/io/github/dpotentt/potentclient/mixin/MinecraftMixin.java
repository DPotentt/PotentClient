package io.github.dpotentt.potentclient.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.blaze3d.systems.TimerQuery;
import io.github.dpotentt.potentclient.OwnKeys;
import io.github.dpotentt.potentclient.feature.Features;
import io.github.dpotentt.potentclient.hud.PotentHud;
import io.github.dpotentt.potentclient.modules.Modules;
import io.github.dpotentt.potentclient.performance.Performance;
//? if >=26.2 <=26.2
//- import io.github.dpotentt.potentclient.ui.hub.Hub;
//? end
import net.minecraft.client.Minecraft;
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
//? if >=26.2 <=26.2
//- import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
//? end

/** The places where the game looks at its own keys, and where a frame begins. */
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
	private void potentClient$frame(CallbackInfo info) {
		//? if >=26.2
		long card = this.timerQuery.get();
		//? else
		//- long card = this.currentFrameProfile != null && this.currentFrameProfile.isDone() ? this.currentFrameProfile.get() : 0;
		//? end
		Performance.frame((Minecraft) (Object) this, card);
		Modules.frame();
	}

	/** The game times the graphics card for its debug screen. A few times a second, it also does it for the performance page. */
	//? if >=26.1
	@ModifyExpressionValue(method = "renderFrame",
	//? else
	//- @ModifyExpressionValue(method = "runTick",
	//? end
			at = @At(value = "INVOKE",
					//? if >=26.1
					// Without what it is given, because that isn't the same in all versions.
					target = "Lnet/minecraft/client/gui/components/debug/DebugScreenEntryList;isCurrentlyEnabled"))
					//? else
					//- // Names are only translated for players if everything is there.
					//- target = "Lnet/minecraft/client/gui/components/debug/DebugScreenEntryList;isCurrentlyEnabled(Lnet/minecraft/resources/Identifier;)Z"))
					//? end
	private boolean potentClient$timeCard(boolean enabled) {
		return enabled || Performance.asksCard();
	}

	@Inject(method = "handleKeybinds", at = @At("TAIL"))
	private void potentClient$keys(CallbackInfo info) {
		OwnKeys.check((Minecraft) (Object) this);
	}

	@Inject(method = "tick", at = @At("TAIL"))
	private void potentClient$features(CallbackInfo info) {
		Features.tick((Minecraft) (Object) this);
		PotentHud.tick((Minecraft) (Object) this);
		Modules.tick((Minecraft) (Object) this);
	}
	//? if >=26.2 <=26.2
	//-
	//- /** Keys for the whole game, such as the one for screenshots, wait while another key is chosen or something is typed. */
	//- @Inject(method = "handleGlobalKeyPress", at = @At("HEAD"), cancellable = true)
	//- private void potentClient$letTheHubHaveIt(CallbackInfoReturnable<Boolean> info) {
	//- 	if (((Minecraft) (Object) this).gui.screen() instanceof Hub hub && hub.isInputCaptured()) {
	//- 		info.setReturnValue(false);
	//- 	}
	//- }
	//? end
}
