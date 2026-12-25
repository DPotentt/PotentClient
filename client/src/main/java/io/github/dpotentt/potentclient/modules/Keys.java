package io.github.dpotentt.potentclient.modules;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.Minecraft;

/** The names of keys in modules. A module can only see that a key is pressed, and never press one. */
final class Keys {
	private static final Map<String, InputConstants.Key> KNOWN = new HashMap<>();

	private Keys() {
	}

	/** @param name such as {@code w}, {@code left_shift} or {@code mouse_left} */
	static InputConstants.Key find(String name) {
		return KNOWN.computeIfAbsent(name, given -> {
			String plain = given.toLowerCase(Locale.ROOT).replace('_', '.');
			try {
				return InputConstants.getKey(plain.startsWith("mouse.") ? "key." + plain : "key.keyboard." + plain);
			} catch (IllegalArgumentException e) {
				throw new ModuleException("there is no key " + given);
			}
		});
	}

	static boolean isDown(String name) {
		Minecraft game = Minecraft.getInstance();
		if (game.gui.screen() != null) {
			return false;
		}
		InputConstants.Key key = find(name);
		if (key.getType() == InputConstants.Type.MOUSE) {
			// The buttons for attacking and using, wherever the player has put them.
			return name.equals("mouse_right") ? game.options.keyUse.isDown() : game.options.keyAttack.isDown();
		}
		return key != InputConstants.UNKNOWN && InputConstants.isKeyDown(key.getValue());
	}
}
