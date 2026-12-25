package io.github.dpotentt.potentclient.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import io.github.dpotentt.potentclient.ui.ScreenHook;
import io.github.dpotentt.potentclient.ui.draw.Theme;
import io.github.dpotentt.potentclient.ui.menu.Backdrop;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tells the mod when a screen has its buttons: after it is opened, and again after the window changes size. And puts our video behind it. */
@Mixin(Screen.class)
abstract class ScreenMixin {
	@Shadow
	protected abstract <T extends GuiEventListener & Renderable & NarratableEntry> T addRenderableWidget(T widget);

	@Inject(method = {"init(II)V", "resize(II)V"}, at = @At("TAIL"))
	private void potentClient$built(int width, int height, CallbackInfo info) {
		ScreenHook.built((Screen) (Object) this, this::addRenderableWidget);
	}

	/** Only what a screen draws gets the colours that a module wants for our menus. */
	//? if >=26.1
	@Inject(method = "extractRenderStateWithTooltipAndSubtitles", at = @At("HEAD"))
	//? else
	//- @Inject(method = "renderWithTooltipAndSubtitles", at = @At("HEAD"))
	//? end
	private void potentClient$menuBegins(CallbackInfo info) {
		Theme.menu(true);
	}

	//? if >=26.1
	@Inject(method = "extractRenderStateWithTooltipAndSubtitles", at = @At("RETURN"))
	//? else
	//- @Inject(method = "renderWithTooltipAndSubtitles", at = @At("RETURN"))
	//? end
	private void potentClient$menuEnds(CallbackInfo info) {
		Theme.menu(false);
	}

	@Inject(method = "extractPanorama", at = @At("HEAD"), cancellable = true)
	private void potentClient$wallpaper(CallbackInfo info, @Local(argsOnly = true) GuiGraphicsExtractor graphics) {
		if (Backdrop.replaces(graphics)) {
			info.cancel();
		}
	}
}
