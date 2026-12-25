package io.github.dpotentt.potentclient.ui.hub;

import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.widget.GameRow;
import io.github.dpotentt.potentclient.ui.widget.Row;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.screens.options.VideoSettingsScreen;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/** The game's video settings, the field of view, which the game keeps somewhere else, and everything of ours about particles. */
final class VideoPage extends GamePage {
	private final Hub hub;
	private final Options options;

	VideoPage(Hub hub, Minecraft game) {
		super(hub, Icon.MONITOR, "options.video", List.of(() -> new VideoSettingsScreen(hub, game, game.options)));
		this.hub = hub;
		this.options = game.options;
	}

	@Override
	protected void fill(List<Row> rows) {
		super.fill(rows);
		// Behind the first heading.
		rows.add(Math.min(1, rows.size()), GameRow.of(this.options.fov().createButton(this.options), this.options.fov()));
		int particles = 0;
		for (int i = 0; i < rows.size(); i++) {
			if (rows.get(i).getMessage().equals(this.options.particles().caption)) {
				particles = i + 1;
			}
		}
		rows.add(particles == 0 ? rows.size() : particles, ParticleRows.entry(this.hub));
	}

	/** The game does this only on its own page, so that page has to do it. */
	boolean scrollWithControl(double x, double y, double scrollX, double scrollY) {
		return this.screens().stream().anyMatch(screen -> screen.mouseScrolled(x, y, scrollX, scrollY));
	}

	/** The game's page compares the values with those from when it was made, so it is made again next time. */
	@Override
	void leave() {
		super.leave();
		this.forget();
	}

	@Override
	@Nullable Component note() {
		//? if >=26.2
		return this.options.isRestartRequiredToApplyVideoSettings() ? Component.translatable("options.restartRequired") : null;
		//? else
		//- return null;
		//? end
	}
}
