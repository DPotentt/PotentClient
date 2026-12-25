package io.github.dpotentt.potentclient.ui.hub;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.widget.ActionRow;
import io.github.dpotentt.potentclient.ui.widget.Heading;
import io.github.dpotentt.potentclient.ui.widget.KeyRow;
import io.github.dpotentt.potentclient.ui.widget.Row;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Options;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/** Which key does what: those of the game, and those of all mods. */
final class KeysPage extends Page {
	private final Options options;
	private final List<KeyRow> keys = new ArrayList<>();
	/** Shown together with what the key belongs to. */
	private final List<KeyRow> others = new ArrayList<>();
	private final ActionRow resetAll = new ActionRow(Component.translatable("controls.resetAll"), Icon.UNDO, input -> this.resetAll());
	private @Nullable KeyRow listening;

	KeysPage(Options options) {
		super(Icon.KEYBOARD, Hub.name("controls.keybinds"));
		this.options = options;
	}

	@Override
	protected void fill(List<Row> rows) {
		this.keys.clear();
		KeyMapping[] sorted = this.options.keyMappings.clone();
		Arrays.sort(sorted);
		KeyMapping.Category category = null;
		for (KeyMapping key : sorted) {
			if (!key.getCategory().equals(category)) {
				category = key.getCategory();
				rows.add(new Heading(category.label()));
			}
			KeyRow row = new KeyRow(key, this::listen, reset -> this.set(reset, reset.key().getDefaultKey()));
			this.keys.add(row);
			rows.add(row);
		}
		rows.addFirst(this.resetAll);
		this.compare();
	}

	KeyRow another(KeyMapping key) {
		KeyRow row = new KeyRow(key, this::listen, reset -> this.set(reset, reset.key().getDefaultKey()));
		row.compare(this.options.keyMappings);
		this.others.removeIf(before -> before.key() == key);
		this.others.add(row);
		return row;
	}

	boolean isListening() {
		return this.listening != null;
	}

	private void listen(KeyRow row) {
		this.stopListening();
		this.listening = row;
		row.listen(true);
	}

	/** Gives the key to the row that waits for one. */
	void take(InputConstants.Key key) {
		KeyRow row = this.listening;
		if (row != null) {
			this.stopListening();
			this.set(row, key);
		}
	}

	private void stopListening() {
		if (this.listening != null) {
			this.listening.listen(false);
			this.listening = null;
		}
	}

	private void set(KeyRow row, InputConstants.Key key) {
		row.key().setKey(key);
		this.changed();
	}

	private void resetAll() {
		for (KeyMapping key : this.options.keyMappings) {
			key.setKey(key.getDefaultKey());
		}
		this.changed();
	}

	private void changed() {
		KeyMapping.resetMapping();
		this.compare();
	}

	private void compare() {
		boolean canReset = false;
		for (KeyMapping key : this.options.keyMappings) {
			canReset |= !key.isDefault();
		}
		this.resetAll.active = canReset;
		this.keys.forEach(row -> row.compare(this.options.keyMappings));
		this.others.forEach(row -> row.compare(this.options.keyMappings));
	}

	/** The keys may have been changed on the game's own screen meanwhile. */
	@Override
	void comeBack() {
		if (this.isMade()) {
			this.compare();
		}
	}

	@Override
	void leave() {
		super.leave();
		this.stopListening();
	}
}
