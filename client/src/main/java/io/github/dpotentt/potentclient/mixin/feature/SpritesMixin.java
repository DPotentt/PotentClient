package io.github.dpotentt.potentclient.mixin.feature;

import com.llamalad7.mixinextras.sugar.Local;
import io.github.dpotentt.potentclient.modules.Looks;
import io.github.dpotentt.potentclient.modules.Sprites;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Everything that the game draws on the screen comes through here, so modules can give it other colours. */
@Mixin(GuiGraphicsExtractor.class)
abstract class SpritesMixin {
	private static final String WHOLE = "blitSprite(Lnet/minecraft/client/gui/GuiPipeline;Lnet/minecraft/resources/Identifier;IIIII)V";
	private static final String PART = "blitSprite(Lnet/minecraft/client/gui/GuiPipeline;Lnet/minecraft/resources/Identifier;IIIIIIIII)V";

	@Inject(method = WHOLE, at = @At("HEAD"), cancellable = true)
	private void potentClient$draw(GuiPipeline pipeline, Identifier sprite, int x, int y, int width, int height, int color, CallbackInfo info) {
		if (Looks.gui() && Sprites.draw((GuiGraphicsExtractor) (Object) this, sprite, x, y, width, height, color)) {
			info.cancel();
		}
	}

	@ModifyVariable(method = WHOLE, at = @At("HEAD"), argsOnly = true, ordinal = 4)
	private int potentClient$tint(int color, @Local(argsOnly = true) Identifier sprite) {
		return Looks.gui() ? Sprites.tint(sprite, color) : color;
	}

	@Inject(method = PART, at = @At("HEAD"), cancellable = true)
	private void potentClient$drawPart(GuiPipeline pipeline, Identifier sprite, int wholeWidth, int wholeHeight, int fromX, int fromY, int x, int y, int width,
			int height, int color, CallbackInfo info) {
		if (Looks.gui()
				&& Sprites.drawPart((GuiGraphicsExtractor) (Object) this, sprite, wholeWidth, wholeHeight, fromX, fromY, x, y, width, height, color)) {
			info.cancel();
		}
	}

	@ModifyVariable(method = PART, at = @At("HEAD"), argsOnly = true, ordinal = 8)
	private int potentClient$tintPart(int color, @Local(argsOnly = true) Identifier sprite) {
		return Looks.gui() ? Sprites.tint(sprite, color) : color;
	}

	@ModifyVariable(method = "innerBlit(Lnet/minecraft/client/gui/GuiPipeline;Lnet/minecraft/resources/Identifier;IIIIFFFFI)V", at = @At("HEAD"),
			argsOnly = true, ordinal = 4)
	private int potentClient$tintTexture(int color, @Local(argsOnly = true) Identifier texture) {
		return Looks.gui() ? Sprites.tintTexture(texture, color) : color;
	}

	//? if >=26.1
	@ModifyVariable(method = "text(Lnet/minecraft/client/gui/Font;Lnet/minecraft/util/FormattedCharSequence;IIIZ)V", at = @At("HEAD"), argsOnly = true, ordinal = 2)
	//? else
	//- @ModifyVariable(method = "drawString(Lnet/minecraft/client/gui/Font;Lnet/minecraft/util/FormattedCharSequence;IIIZ)V", at = @At("HEAD"), argsOnly = true, ordinal = 2)
	//? end
	private int potentClient$words(int color) {
		return Looks.gui() ? Sprites.text(color) : color;
	}
}
