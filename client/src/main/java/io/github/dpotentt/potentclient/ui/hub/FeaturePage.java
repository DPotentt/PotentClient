package io.github.dpotentt.potentclient.ui.hub;

import io.github.dpotentt.potentclient.feature.Feature;
import io.github.dpotentt.potentclient.feature.Features;
import io.github.dpotentt.potentclient.ui.Texts;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.options.OptionRows;
import io.github.dpotentt.potentclient.ui.widget.ActionRow;
import io.github.dpotentt.potentclient.ui.widget.Row;
import io.github.dpotentt.potentclient.ui.widget.TextRow;
import io.github.dpotentt.potentclient.ui.widget.ToggleRow;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.KeyMapping;

/** A card for each feature of a group. The particles are in the video settings instead, next to what the game has about them. */
final class FeaturePage extends Page {
	private final Hub hub;
	private final Feature.Group group;

	FeaturePage(Hub hub, Feature.Group group, Icon icon) {
		super(icon, Texts.of("page." + group.name().toLowerCase(Locale.ROOT)));
		this.hub = hub;
		this.group = group;
	}

	@Override
	protected void fill(List<Row> rows) {
		this.addFeatures(rows);
	}

	void addFeatures(List<Row> rows) {
		Features.all().stream().filter(feature -> feature.group() == this.group && feature != Features.PARTICLES)
				.sorted(Comparator.comparing(feature -> feature.name().getString(), String.CASE_INSENSITIVE_ORDER))
				.forEach(feature -> rows.add(new ThingCard(new Thing(feature.name(), feature.explanation(), feature.icon(), feature::isOwnOn,
						() -> false, () -> toggle(feature), () -> this.hub.openDetails(feature.name(), this.rows(feature))))));
	}

	private static void toggle(Feature feature) {
		feature.turn(!feature.isOwnOn());
		Features.save();
	}

	List<Row> rows(Feature feature) {
		OptionRows.Change change = new OptionRows.Change() {
			@Override
			public void before(boolean step) {
			}

			@Override
			public void after() {
				feature.changed();
			}
		};
		List<Row> rows = new ArrayList<>();
		rows.add(new TextRow(feature.explanation(), 0));
		if (feature.isDecided()) {
			rows.add(new TextRow(Texts.of("module.decides"), Palette.PURPLE_LIGHT));
		}
		rows.add(new ToggleRow(Texts.of("feature.on"), feature::isOwnOn, () -> toggle(feature)));
		for (KeyMapping key : feature.keys()) {
			rows.add(this.hub.keyRow(key));
		}
		feature.options().forEach(option -> rows.add(OptionRows.of(option, change)));
		rows.addAll(this.more(feature));
		rows.add(new ActionRow(Texts.of("hud.reset"), Icon.UNDO, input -> {
			feature.reset();
			this.hub.changeDetails(this.rows(feature));
		}));
		return rows;
	}

	/** What only one of the features has. */
	private List<Row> more(Feature feature) {
		return feature == Features.WAYPOINTS ? WaypointRows.all(this.hub, () -> this.rows(feature)) : List.of();
	}

	/** Sliders change something in every moment, so it is only saved here. */
	@Override
	void leave() {
		super.leave();
		Features.save();
	}
}
