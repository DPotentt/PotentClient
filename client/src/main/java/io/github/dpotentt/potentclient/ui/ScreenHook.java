package io.github.dpotentt.potentclient.ui;

import java.util.function.Consumer;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;

/** Where the game's screens call the mod (see ScreenMixin). */
public final class ScreenHook {
	private static Listener listener = (screen, add) -> { };

	private ScreenHook() {
	}

	public static void listen(Listener to) {
		listener = to;
	}

	public static void built(Screen screen, Consumer<AbstractWidget> add) {
		listener.built(screen, add);
	}

	@FunctionalInterface
	public interface Listener {
		/** @param add puts one more button or other widget on the screen */
		void built(Screen screen, Consumer<AbstractWidget> add);
	}
}
