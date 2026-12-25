package io.github.dpotentt.potentclient.ui.hub;

import io.github.dpotentt.potentclient.PotentClient;
import io.github.dpotentt.potentclient.game.GameDetails;
import io.github.dpotentt.potentclient.link.LaunchFile;
import io.github.dpotentt.potentclient.link.LauncherLink;
import io.github.dpotentt.potentclient.link.LauncherSettings;
import io.github.dpotentt.potentclient.settings.ClientSettings;
import io.github.dpotentt.potentclient.ui.Texts;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.widget.CopyRow;
import io.github.dpotentt.potentclient.ui.widget.GameRow;
import io.github.dpotentt.potentclient.ui.widget.Heading;
import io.github.dpotentt.potentclient.ui.widget.InfoRow;
import io.github.dpotentt.potentclient.ui.widget.Row;
import io.github.dpotentt.potentclient.ui.widget.TextRow;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/** Potent Client's own switches, which versions are running, and what the launcher set. */
final class ClientPage extends Page {
	private final GameDetails details = GameDetails.read();
	private final LauncherLink link = PotentClient.link();

	ClientPage() {
		super(Icon.FLASK, Texts.of("name"));
	}

	@Override
	protected void fill(List<Row> rows) {
		ClientSettings settings = PotentClient.settings();
		rows.add(new Heading(Texts.of("client.interface")));
		rows.add(OwnSwitch.of("client.main_menu", settings.mainMenu, on -> settings.mainMenu = on));
		rows.add(OwnSwitch.of("client.settings_menu", settings.settingsMenu, on -> settings.settingsMenu = on));
		ClientSettings.Behind behind = settings.behindMenus == null ? ClientSettings.Behind.VIDEO : settings.behindMenus;
		rows.add(GameRow.of(CycleButton.builder(ClientSettings.Behind::label, behind).withValues(ClientSettings.Behind.values())
				.withTooltip(value -> Tooltip.create(Texts.of("client.behind_menus.hint")))
				.create(Texts.of("client.behind_menus"), (button, value) -> {
					settings.behindMenus = value;
					PotentClient.settingsChanged();
				}), null));
		rows.add(OwnSwitch.of("client.animations", settings.animations, on -> settings.animations = on));
		rows.add(OwnSwitch.of("client.friend_cards", settings.friendCards, on -> settings.friendCards = on));

		rows.add(new Heading(Texts.of("version.title")));
		rows.add(this.status());
		LaunchFile atStart = this.link.atStart();
		rows.add(info("mod", this.details.mod()));
		rows.add(new InfoRow(Texts.of("version.launcher"),
				atStart == null ? Texts.of("version.unknown") : Component.literal(atStart.launcherVersion())));
		rows.add(info("minecraft", this.details.minecraft()));
		rows.add(info("loader", this.details.loader()));
		rows.add(info("java", this.details.java()));
		rows.add(new InfoRow(Texts.of("version.graphics"), this.graphics(atStart)));
		rows.add(info("gpu", this.details.device()));
		rows.add(new CopyRow(Texts.of("version.copy"), Texts.of("version.copy.hint"), () -> this.details.report(this.link)));

		if (atStart != null) {
			rows.add(new Heading(Texts.of("version.from_launcher")));
			rows.add(this.launcher("preset", now -> Texts.orElse("preset." + now.preset(), now.preset())));
			rows.add(this.launcher("frames", ClientPage::frames));
			rows.add(this.launcher("memory", now -> memory(atStart.settings().memoryMb(), now.memoryMb())));
		}
	}

	private Row status() {
		LaunchFile atStart = this.link.atStart();
		return switch (this.link.state()) {
			case ALONE -> new TextRow(Texts.of("version.alone"), Palette.FAINT);
			case UNREADABLE -> new TextRow(Texts.of("version.unreadable"), Palette.WARNING);
			case OTHER_VERSION -> new TextRow(
					Texts.of("version.other", atStart == null ? "?" : atStart.modVersion(), this.details.mod()), Palette.WARNING);
			case MATCHED -> new TextRow(Texts.of("version.matched"), Palette.PURPLE);
		};
	}

	private static Row info(String key, String value) {
		return new InfoRow(Texts.of("version." + key), Component.literal(value));
	}

	/** These can change in the launcher while the game runs. */
	private Row launcher(String key, Function<LauncherSettings, Component> value) {
		return new InfoRow(Texts.of("version." + key), () -> {
			LaunchFile latest = this.link.latest();
			return latest == null ? Texts.of("version.unknown") : value.apply(latest.settings());
		});
	}

	private static Component frames(LauncherSettings settings) {
		Component limit = settings.fpsLimit() == 0
				? Texts.of("version.no_limit")
				: Texts.of("version.limit", settings.fpsLimit());
		return Texts.of(settings.vsync() ? "version.vsync_on" : "version.vsync_off", limit);
	}

	/** The game quietly takes the other backend if the chosen one doesn't work. */
	private Component graphics(@Nullable LaunchFile atStart) {
		String used = this.details.graphics();
		String chosen = switch (atStart == null ? "auto" : atStart.settings().graphics()) {
			case "vulkan" -> "Vulkan";
			case "opengl" -> "OpenGL";
			default -> used;
		};
		return used.equals(chosen) ? Component.literal(used) : Texts.of("version.not_chosen", used, chosen);
	}

	private static Component memory(int atStartMb, int nowMb) {
		return atStartMb == nowMb
				? Component.literal(gigabytes(atStartMb))
				: Texts.of("version.next_time", gigabytes(atStartMb), gigabytes(nowMb));
	}

	private static String gigabytes(int megabytes) {
		return megabytes % 1024 == 0
				? megabytes / 1024 + " GB"
				: String.format(Locale.ROOT, "%.1f GB", megabytes / 1024.0);
	}
}
