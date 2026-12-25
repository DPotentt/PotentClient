package io.github.dpotentt.potentclient.ui.hub;

import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.widget.Row;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/** One page of the hub. Its rows are made when somebody wants to see them. */
abstract class Page {
	private final Icon icon;
	private final Component name;
	private @Nullable List<Row> rows;

	Page(Icon icon, Component name) {
		this.icon = icon;
		this.name = name;
	}

	protected abstract void fill(List<Row> rows);

	final Icon icon() {
		return this.icon;
	}

	final Component name() {
		return this.name;
	}

	final List<Row> rows() {
		if (this.rows == null) {
			List<Row> made = new ArrayList<>();
			this.fill(made);
			this.rows = List.copyOf(made);
		}
		return this.rows;
	}

	final boolean isMade() {
		return this.rows != null;
	}

	/** Makes the rows again when they are needed next. */
	final void forget() {
		this.rows = null;
	}

	/** Called 20 times a second once the rows are made. */
	void tick() {
	}

	/** Called when the hub is visible, for the first time or again after another screen. */
	void comeBack() {
	}

	/** Called when the hub closes or opens another screen. */
	void leave() {
		if (this.rows != null) {
			this.rows.forEach(Row::leave);
		}
	}

	/** What the player should know about their changes, or nothing. */
	@Nullable Component note() {
		return null;
	}
}
