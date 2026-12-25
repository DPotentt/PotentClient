package io.github.dpotentt.potentclient.hud;

import io.github.dpotentt.potentclient.settings.SavedFile;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;

/** All elements of the HUD, with their places as the player has arranged them. */
public final class HudLayout {
	private final SavedFile<HudFile> file;
	/** As it is in the file, also for elements of mods that aren't there at the moment. */
	private Map<String, SavedElement> saved;
	private final List<HudItem> registered = new ArrayList<>();
	private final List<HudItem> items = new ArrayList<>();
	private final List<HudItem> modules = new ArrayList<>();
	/** To notice changes. */
	private Map<String, SavedElement> unchanged = Map.of();

	public HudLayout(SavedFile<HudFile> file) {
		this.file = file;
		Map<String, SavedElement> found = file.read().elements;
		this.saved = found == null ? Map.of() : found;
	}

	/**
	 * Adds an element where the player has left it, or where it wants to be.
	 *
	 * @param id with the name of the mod, such as {@code my-mod:clock}
	 * @throws IllegalArgumentException if there already is an element with this id
	 */
	public HudItem add(Identifier id, HudElement element) {
		if (this.registered.stream().anyMatch(other -> other.id().equals(id))) {
			throw new IllegalArgumentException("The HUD already has an element called " + id);
		}
		boolean untouched = this.isUntouched();
		HudItem item = new HudItem(id, element);
		SavedElement before = this.saved.get(id.toString());
		if (before != null) {
			item.restore(before);
		}
		this.registered.add(item);
		this.items.add(item);
		this.sort(this.saved);
		if (untouched) {
			this.unchanged = this.remember();
		}
		return item;
	}

	/** Takes the elements of modules away that are off now, and adds the new ones. They come and go while the game runs. */
	public void replaceModules(List<? extends HudElement> wanted, Function<HudElement, Identifier> name) {
		this.save();
		boolean untouched = this.isUntouched();
		this.registered.removeAll(this.modules);
		this.items.removeAll(this.modules);
		this.modules.clear();
		if (untouched) {
			this.unchanged = this.remember();
		}
		for (HudElement element : wanted) {
			this.modules.add(this.add(name.apply(element), element));
		}
	}

	/** Elements that aren't in the list are above the others. */
	private void sort(Map<String, SavedElement> order) {
		List<String> ids = List.copyOf(order.keySet());
		this.items.sort(Comparator.comparingInt(item -> {
			int place = ids.indexOf(item.id().toString());
			return place < 0 ? Integer.MAX_VALUE : place;
		}));
	}

	/** From the lowest to the uppermost. */
	public List<HudItem> items() {
		return Collections.unmodifiableList(this.items);
	}

	public void toTop(HudItem item) {
		this.items.remove(item);
		this.items.add(item);
	}

	/** @return everything that the player can change, to go back to it later */
	public Map<String, SavedElement> remember() {
		Map<String, SavedElement> now = new LinkedHashMap<>();
		for (HudItem item : this.items) {
			now.put(item.id().toString(), item.save());
		}
		return now;
	}

	/** @param before what {@link #remember} has returned */
	public void restore(Map<String, SavedElement> before) {
		for (HudItem item : this.items) {
			SavedElement then = before.get(item.id().toString());
			if (then != null) {
				item.restore(then);
			}
		}
		this.sort(before);
	}

	/** Everything is where it was before the player has moved something. */
	public void reset() {
		this.items.clear();
		this.items.addAll(this.registered);
		this.items.forEach(HudItem::reset);
	}

	/** Writes the file, but only if something has changed. */
	public void save() {
		if (this.isUntouched()) {
			return;
		}
		Map<String, SavedElement> now = this.remember();
		Map<String, SavedElement> all = new LinkedHashMap<>(this.saved);
		all.keySet().removeAll(now.keySet());
		all.putAll(now);
		HudFile next = new HudFile();
		next.elements = all;
		this.file.write(next);
		this.saved = all;
		this.unchanged = now;
	}

	/** Whether everything is as it was saved, also the order, which two equal maps don't need to have in common. */
	private boolean isUntouched() {
		return List.copyOf(this.remember().entrySet()).equals(List.copyOf(this.unchanged.entrySet()));
	}

	public @Nullable HudItem find(Identifier id) {
		return this.items.stream().filter(item -> item.id().equals(id)).findFirst().orElse(null);
	}
}
