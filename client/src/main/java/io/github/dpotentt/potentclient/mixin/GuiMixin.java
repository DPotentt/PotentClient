package io.github.dpotentt.potentclient.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import io.github.dpotentt.potentclient.ui.OwnScreens;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Every screen of the game is opened in one place, so this is where ours take over. */
@Mixin(Gui.class)
abstract class GuiMixin {
	@ModifyVariable(method = "setScreen", at = @At("HEAD"), argsOnly = true)
	private @Nullable Screen potentClient$own(@Nullable Screen screen) {
		return OwnScreens.insteadOf(screen);
	}

	/** Without a world, opening "no screen" means the title screen. */
	@ModifyExpressionValue(method = "setScreen",
			at = @At(value = "NEW", target = "()Lnet/minecraft/client/gui/screens/TitleScreen;"))
	private TitleScreen potentClient$ownTitle(TitleScreen screen) {
		return OwnScreens.insteadOf(screen) instanceof TitleScreen own ? own : screen;
	}
}
