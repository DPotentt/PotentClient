package io.github.dpotentt.potentclient.settings;

import com.google.gson.annotations.SerializedName;
import io.github.dpotentt.potentclient.hud.Backgrounds;
import io.github.dpotentt.potentclient.ui.Texts;
import java.util.Locale;
import net.minecraft.network.chat.Component;

/** What the player has chosen for Potent Client itself. What is missing in the file keeps the value from here. */
public final class ClientSettings {
	public static final int FORMAT = 1;

	/** Whether the game's own menus are replaced. */
	@SerializedName("main_menu")
	public boolean mainMenu = true;
	@SerializedName("settings_menu")
	public boolean settingsMenu = true;

	/** What is behind the main menu, and behind the others outside of a world. */
	@SerializedName("behind_menus")
	public Behind behindMenus = Behind.VIDEO;

	/** Whether the menus move. */
	@SerializedName("animations")
	public boolean animations = true;

	/** Whether messages from friends are shown while playing. */
	@SerializedName("friend_cards")
	public boolean friendCards = true;

	/** Whether the elements of the HUD are shown. */
	@SerializedName("hud")
	public boolean hud = true;

	/** What is behind all elements of the HUD. */
	@SerializedName("hud_backgrounds")
	public Backgrounds hudBackgrounds = Backgrounds.ROUNDED;

	/** Whether elements line up with each other and with the screen while they are moved. */
	@SerializedName("hud_snapping")
	public boolean hudSnapping = true;

	public enum Behind {
		@SerializedName("video")
		VIDEO,
		/** The game's own, which turns. */
		@SerializedName("landscape")
		LANDSCAPE,
		@SerializedName("plain")
		PLAIN;

		public Component label() {
			return Texts.of("client.behind_menus." + this.name().toLowerCase(Locale.ROOT));
		}
	}
}
