package io.github.dpotentt.potentclient.gametest.mixin;

import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.input.KeyEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** What happens when the window system says that a key was pressed. */
@Mixin(KeyboardHandler.class)
public interface KeyboardHandlerAccessor {
	@Invoker("keyPress")
	void press(long window, int action, KeyEvent event);
}
