package io.github.dpotentt.potentclient.mixin;

import io.github.dpotentt.potentclient.ui.OwnScreens;
import net.minecraft.client.InputType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Up to Minecraft 26.3, only a click tells the game that somebody uses the mouse. On our screens, moving it a little is enough,
 * so that what is under it lights up.
 */
@Mixin(MouseHandler.class)
abstract class MouseHandlerMixin {
	@Unique
	private static final double potent$FAR = 7;

	@Shadow
	@Final
	private Minecraft minecraft;
	@Shadow
	private double xpos;
	@Shadow
	private double ypos;
	@Shadow
	private boolean mouseGrabbed;

	/** Where it was when the game last thought of something else than the mouse. */
	@Unique
	private double potent$fromX;
	@Unique
	private double potent$fromY;
	@Unique
	private boolean potent$waits;

	@Inject(method = "onMove", at = @At("HEAD"))
	private void potentClient$from(CallbackInfo info) {
		boolean waits = !this.minecraft.getLastInputType().isMouse();
		if (waits && !this.potent$waits) {
			this.potent$fromX = this.xpos;
			this.potent$fromY = this.ypos;
		}
		this.potent$waits = waits;
	}

	@Inject(method = "onMove", at = @At("TAIL"))
	private void potentClient$moved(CallbackInfo info) {
		if (this.potent$waits && !this.mouseGrabbed && OwnScreens.followTheMouse()
				&& Math.hypot(this.xpos - this.potent$fromX, this.ypos - this.potent$fromY) > potent$FAR * this.minecraft.getWindow().getGuiScale()) {
			this.minecraft.setLastInputType(InputType.MOUSE);
		}
	}
}
