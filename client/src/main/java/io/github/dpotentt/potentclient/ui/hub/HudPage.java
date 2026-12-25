package io.github.dpotentt.potentclient.ui.hub;

import io.github.dpotentt.potentclient.PotentClient;
import io.github.dpotentt.potentclient.hud.Backgrounds;
import io.github.dpotentt.potentclient.hud.HudItem;
import io.github.dpotentt.potentclient.hud.HudLayout;
import io.github.dpotentt.potentclient.hud.PotentHud;
import io.github.dpotentt.potentclient.hud.Spot;
import io.github.dpotentt.potentclient.settings.ClientSettings;
import io.github.dpotentt.potentclient.ui.Texts;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.editor.ItemOptions;
import io.github.dpotentt.potentclient.ui.widget.GameRow;
import io.github.dpotentt.potentclient.ui.widget.Heading;
import io.github.dpotentt.potentclient.ui.widget.Row;
import io.github.dpotentt.potentclient.ui.widget.TextRow;
import java.util.Comparator;
import java.util.List;
import java.util.function.UnaryOperator;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Tooltip;

/** Whether the HUD is shown, and a card for each of its elements. */
final class HudPage extends Page {
	private final Hub hub;
	private final ItemOptions.Changes changes = new ItemOptions.Changes() {
		@Override
		public void before(String what, boolean step) {
			// Only the editor can undo something.
		}

		@Override
		public void spot(String what, HudItem item, UnaryOperator<Spot> change) {
			item.spot(change.apply(item.spot()));
		}

		@Override
		public void after(HudItem item) {
			HudPage.this.hub.changeDetails(ItemOptions.rows(item, this));
		}
	};

	HudPage(Hub hub) {
		super(Icon.LAYOUT, Texts.of("page.hud"));
		this.hub = hub;
	}

	@Override
	protected void fill(List<Row> rows) {
		ClientSettings settings = PotentClient.settings();
		rows.add(OwnSwitch.of("hud.show", settings.hud, on -> settings.hud = on));
		rows.add(GameRow.of(CycleButton.builder(Backgrounds::label, Backgrounds.chosen()).withValues(Backgrounds.values())
				.withTooltip(value -> Tooltip.create(Texts.of("hud.backgrounds.hint")))
				.create(Texts.of("hud.backgrounds"), (button, value) -> {
					settings.hudBackgrounds = value;
					PotentClient.settingsChanged();
				}), null));
		this.addElements(rows);
	}

	void addElements(List<Row> rows) {
		rows.add(new Heading(Texts.of("hud.elements")));
		HudLayout layout = PotentHud.layout();
		if (layout.items().isEmpty()) {
			rows.add(new TextRow(Texts.of("hud.none"), 0));
		}
		layout.items().stream().sorted(Comparator.comparing(item -> item.element().name().getString(), String.CASE_INSENSITIVE_ORDER))
				.forEach(item -> rows.add(new ThingCard(new Thing(item.element().name(), item.element().explanation(),
						item.element().icon(), () -> item.spot().visible(), item::hasFailed, () -> {
							ItemOptions.toggle(item, this.changes);
							layout.save();
						}, () -> this.hub.openDetails(item.element().name(), ItemOptions.rows(item, this.changes))))));
	}

	/** Sliders change something in every moment, so it is only saved here. */
	@Override
	void leave() {
		super.leave();
		PotentHud.layout().save();
	}
}
