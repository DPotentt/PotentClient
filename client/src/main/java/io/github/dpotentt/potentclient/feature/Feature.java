package io.github.dpotentt.potentclient.feature;

import com.google.gson.JsonPrimitive;
import io.github.dpotentt.potentclient.OwnKeys;
import io.github.dpotentt.potentclient.ui.Texts;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/**
 * Something that Potent Client adds to the game or changes about it, apart from the elements of the HUD. The player can
 * switch it off as a whole, and then the game is exactly as it would be without it.
 */
public abstract class Feature {
	/** The page that it is on. */
	public enum Group {
		/** What the game itself shows over the world. */
		SCREEN,
		/** How playing works. */
		PLAYING,
		/** How the world looks. */
		WORLD
	}

	private final String id;
	private final Group group;
	private final Icon icon;
	private final boolean start;
	protected final Options options = new Options();
	private final List<KeyMapping> keys = new ArrayList<>();
	private boolean on;
	/** What a module wants instead. It is never saved. */
	private @Nullable Boolean decided;

	/**
	 * @param id    what it is called in the file, and among the texts as {@code feature.<id>}
	 * @param start whether it is on until the player decides
	 */
	protected Feature(String id, Group group, Icon icon, boolean start) {
		this.id = id;
		this.group = group;
		this.icon = icon;
		this.start = start;
		this.on = start;
	}

	public final String id() {
		return this.id;
	}

	public final Group group() {
		return this.group;
	}

	public final Icon icon() {
		return this.icon;
	}

	public final Component name() {
		return Texts.of("feature." + this.id);
	}

	public final Component explanation() {
		return Texts.of("feature." + this.id + ".hint");
	}

	public final List<Option<?>> options() {
		return this.options.all();
	}

	/** The keys that belong to it. They are in the game's own list as well. */
	public final List<KeyMapping> keys() {
		return Collections.unmodifiableList(this.keys);
	}

	/**
	 * @param name what it is called among the texts, as {@code key.potent-client.<name>}
	 * @param code the key that it is at first, or -1 for none
	 */
	protected final KeyMapping key(String name, int code) {
		KeyMapping key = OwnKeys.make(name, code);
		this.keys.add(key);
		return key;
	}

	public final boolean isOn() {
		return this.decided == null ? this.on : this.decided;
	}

	/** Whether the player has switched it on, whatever a module makes of it. */
	public final boolean isOwnOn() {
		return this.on;
	}

	/** @param wanted nothing leaves it to the player again */
	public final void decide(@Nullable Boolean wanted) {
		boolean before = this.isOn();
		this.decided = wanted;
		if (this.isOn() != before) {
			this.changed();
		}
	}

	/** Whether a module has a say in it at the moment. */
	public final boolean isDecided() {
		return this.decided != null || this.options().stream().anyMatch(Option::isDecided);
	}

	/** The change is saved with {@link Features#save}. */
	public final void turn(boolean on) {
		if (this.on != on) {
			this.on = on;
			this.changed();
		}
	}

	/** What else the player has chosen that belongs in the file, but isn't one of the {@link #options}, because there is so much of it. */
	protected List<Option<?>> more() {
		return List.of();
	}

	/** @param saved everything that is in the file, also the options that are known already */
	protected void restoreMore(Map<String, JsonPrimitive> saved) {
	}

	protected void resetMore() {
	}

	/** Called after it has been switched on or off, and after its options have changed. */
	public void changed() {
	}

	/** Called 20 times a second while there is a world, but only while it is on. */
	protected void tick(Minecraft game) {
	}

	/** Called 20 times a second while the player is in the world and no screen is open, also while it is off. */
	protected void checkKeys(Minecraft game) {
	}

	/** @param saved what the player has chosen, or nothing if that is what it begins with */
	final void start(@Nullable Boolean saved) {
		this.on = saved == null ? this.start : saved;
		this.changed();
	}

	final boolean isAtStart() {
		return this.on == this.start;
	}

	public final void reset() {
		this.on = this.start;
		this.options().forEach(Option::reset);
		this.resetMore();
		this.changed();
	}
}
