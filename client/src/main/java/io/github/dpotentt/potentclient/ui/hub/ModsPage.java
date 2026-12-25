package io.github.dpotentt.potentclient.ui.hub;

import com.mojang.blaze3d.Blaze3D;
import io.github.dpotentt.potentclient.PotentClient;
import io.github.dpotentt.potentclient.ui.Texts;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.widget.ActionRow;
import io.github.dpotentt.potentclient.ui.widget.Heading;
import io.github.dpotentt.potentclient.ui.widget.InfoRow;
import io.github.dpotentt.potentclient.ui.widget.Row;
import io.github.dpotentt.potentclient.ui.widget.TextRow;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.metadata.CustomValue;
import net.fabricmc.loader.api.metadata.ModMetadata;
import net.fabricmc.loader.api.metadata.ModOrigin;
import net.fabricmc.loader.api.metadata.Person;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/** The mods that are running. */
final class ModsPage extends Page {
	private static final Comparator<ModContainer> BY_NAME =
			Comparator.comparing(mod -> mod.getMetadata().getName(), String.CASE_INSENSITIVE_ORDER);

	private final Hub hub;
	private final ModIcons icons = new ModIcons();

	ModsPage(Hub hub) {
		super(Icon.CUBE, Texts.of("page.installed"));
		this.hub = hub;
	}

	@Override
	protected void fill(List<Row> rows) {
		ActionRow folder = new ActionRow(Texts.of("mods.folder"), Icon.FOLDER, input -> openFolder());
		folder.hint(Texts.of("mods.folder.hint"));
		rows.add(folder);
		this.addMods(rows);
	}

	void addMods(List<Row> rows) {
		List<ModContainer> mods = new ArrayList<>();
		List<ModContainer> libraries = new ArrayList<>();
		List<ModContainer> game = new ArrayList<>();
		for (ModContainer mod : FabricLoader.getInstance().getAllMods()) {
			if (mod.getContainingMod().isPresent()) {
				continue;
			}
			if (mod.getMetadata().getType().equals("builtin") || mod.getMetadata().getId().equals("fabricloader")) {
				game.add(mod);
			} else {
				(isLibrary(mod.getMetadata()) ? libraries : mods).add(mod);
			}
		}
		this.add(rows, Texts.of("mods.installed", mods.size()), mods);
		this.add(rows, Texts.of("mods.libraries", libraries.size()), libraries);
		this.add(rows, Texts.of("mods.game"), game);
	}

	private void add(List<Row> rows, Component heading, List<ModContainer> mods) {
		if (mods.isEmpty()) {
			return;
		}
		rows.add(new Heading(heading));
		mods.sort(BY_NAME);
		mods.forEach(mod -> rows.add(new ModCard(mod, this.icons, this::open)));
	}

	private void open(ModContainer mod) {
		ModMetadata about = mod.getMetadata();
		List<Row> rows = new ArrayList<>();
		if (!about.getDescription().isBlank()) {
			rows.add(new TextRow(Component.literal(about.getDescription().strip()), 0));
		}
		addInfo(rows, "version.title", about.getVersion().getFriendlyString());
		addInfo(rows, "mods.authors", people(about.getAuthors()));
		addInfo(rows, "mods.contributors", people(about.getContributors()));
		addInfo(rows, "mods.licence", String.join(", ", about.getLicense()));
		addInfo(rows, "mods.id", about.getId());
		if (mod.getOrigin().getKind() == ModOrigin.Kind.PATH && !about.getType().equals("builtin")) {
			addInfo(rows, "mods.file", mod.getOrigin().getPaths().stream()
					.map(Path::getFileName).filter(name -> name != null).map(Path::toString).collect(Collectors.joining(", ")));
		}
		addInfo(rows, "mods.includes", mod.getContainedMods().stream().sorted(BY_NAME)
				.map(part -> part.getMetadata().getName()).collect(Collectors.joining(", ")));
		this.addLink(rows, about, "homepage");
		this.addLink(rows, about, "sources");
		this.addLink(rows, about, "issues");
		this.hub.openDetails(Component.literal(about.getName()), rows);
	}

	private static void addInfo(List<Row> rows, String key, String value) {
		if (!value.isEmpty()) {
			rows.add(new InfoRow(Texts.of(key), Component.literal(value)));
		}
	}

	private static String people(Collection<Person> people) {
		return people.stream().map(Person::getName).collect(Collectors.joining(", "));
	}

	/** The game asks before it opens a link, and shows where it leads. */
	private void addLink(List<Row> rows, ModMetadata about, String kind) {
		about.getContact().get(kind).map(ModsPage::webAddress).ifPresent(address -> rows.add(
				new ActionRow(Texts.of("mods." + kind), Icon.LINK, input -> ConfirmLinkScreen.confirmLinkNow(this.hub, address, false))));
	}

	/** Mods can write anything there, and only web pages should be opened. */
	private static @Nullable URI webAddress(String text) {
		try {
			URI address = URI.create(text.strip());
			String scheme = address.getScheme();
			return "https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme) ? address : null;
		} catch (IllegalArgumentException e) {
			return null;
		}
	}

	/** Many mods say that they are only there for others, in the way that Mod Menu has introduced. */
	private static boolean isLibrary(ModMetadata about) {
		CustomValue modmenu = about.getCustomValue("modmenu");
		if (modmenu == null || modmenu.getType() != CustomValue.CvType.OBJECT) {
			return false;
		}
		CustomValue badges = modmenu.getAsObject().get("badges");
		if (badges != null && badges.getType() == CustomValue.CvType.ARRAY) {
			for (CustomValue badge : badges.getAsArray()) {
				if (badge.getType() == CustomValue.CvType.STRING && badge.getAsString().equals("library")) {
					return true;
				}
			}
		}
		return false;
	}

	private static void openFolder() {
		Path folder = FabricLoader.getInstance().getGameDir().resolve("mods");
		try {
			Files.createDirectories(folder);
		} catch (IOException e) {
			PotentClient.LOG.warn("Can't make the mods folder", e);
		}
		Blaze3D.openPath(folder);
	}
}
