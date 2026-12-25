package io.github.dpotentt.potentclient;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.dpotentt.potentclient.feature.Features;
import io.github.dpotentt.potentclient.hud.elements.OwnElements;
import io.github.dpotentt.potentclient.ui.editor.HudEditor;
import io.github.dpotentt.potentclient.ui.friends.FriendsScreen;
import io.github.dpotentt.potentclient.ui.hub.Hub;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

/** Potent Client's own keys. They are in the same list as those of the game, and saved with them. */
public final class OwnKeys {
	private static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(PotentClient.id("keys"));
	public static final KeyMapping MENU = make("menu", InputConstants.KEY_RSHIFT);

	/** For keys that the player has to choose first. The number isn't the same in all versions of the game, and a wrong one makes the newest ones crash. */
	public static final int NONE = InputConstants.UNKNOWN.getValue();

	/** Straight to the mods and the settings. Without a key at first, so that it takes none away. */
	public static final KeyMapping WINDOW = make("window", NONE);

	/** To the friends and the chat with them. */
	public static final KeyMapping FRIENDS = make("friends", NONE);

	private OwnKeys() {
	}

	/**
	 * @param name what it is called among the texts, as {@code key.potent-client.<name>}
	 * @param code the key that it is at first, or {@link #NONE}
	 */
	public static KeyMapping make(String name, int code) {
		return new KeyMapping("key.potent-client." + name, code, CATEGORY);
	}

	/** Called before the game reads which keys the player has chosen (see OptionsMixin). */
	public static KeyMapping[] addTo(KeyMapping[] keys) {
		if (Arrays.asList(keys).contains(MENU)) {
			return keys;
		}
		List<KeyMapping> all = new ArrayList<>(Arrays.asList(keys));
		all.add(MENU);
		all.add(WINDOW);
		all.add(FRIENDS);
		all.addAll(Features.keys());
		all.addAll(OwnElements.keys());
		return all.toArray(KeyMapping[]::new);
	}

	/** Called when the game has read them. Potent Client 0.1.0 has saved keys on 26.3 and newer that don't exist, for "none". */
	public static void repair(KeyMapping[] keys) {
		boolean repaired = false;
		for (KeyMapping key : keys) {
			if (key.getName().startsWith("key.potent-client.") && key.saveString().endsWith(".-1")) {
				key.setKey(InputConstants.UNKNOWN);
				repaired = true;
			}
		}
		if (repaired) {
			KeyMapping.resetMapping();
		}
	}

	/** Called 20 times a second while no screen is open (see MinecraftMixin). */
	public static void check(Minecraft game) {
		while (MENU.consumeClick()) {
			game.gui.setScreen(new HudEditor(null));
		}
		while (WINDOW.consumeClick()) {
			game.gui.setScreen(new Hub(null, Hub.lastPlace()));
		}
		while (FRIENDS.consumeClick()) {
			game.gui.setScreen(new FriendsScreen(null));
		}
		Features.checkKeys(game);
		OwnElements.checkKeys();
	}
}
