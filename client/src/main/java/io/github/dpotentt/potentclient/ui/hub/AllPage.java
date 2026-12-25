package io.github.dpotentt.potentclient.ui.hub;

import io.github.dpotentt.potentclient.ui.Texts;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.widget.Heading;
import io.github.dpotentt.potentclient.ui.widget.Row;
import java.util.List;

/** The cards of all pages below it: the elements of the HUD, the other features, and the mods. */
final class AllPage extends Page {
	private final HudPage hud;
	private final List<FeaturePage> features;
	private final ModsPage mods;

	AllPage(HudPage hud, List<FeaturePage> features, ModsPage mods) {
		super(Icon.LAYERS, Texts.of("page.all"));
		this.hud = hud;
		this.features = features;
		this.mods = mods;
	}

	@Override
	protected void fill(List<Row> rows) {
		this.hud.addElements(rows);
		for (FeaturePage page : this.features) {
			rows.add(new Heading(page.name()));
			page.addFeatures(rows);
		}
		this.mods.addMods(rows);
	}
}
