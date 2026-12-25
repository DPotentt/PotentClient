package io.github.dpotentt.potentclient.feature;

import io.github.dpotentt.potentclient.PotentClient;
import io.github.dpotentt.potentclient.features.BlockOutline;
import io.github.dpotentt.potentclient.features.BoxPreview;
import io.github.dpotentt.potentclient.features.Chat;
import io.github.dpotentt.potentclient.features.CopyPlace;
import io.github.dpotentt.potentclient.features.Crosshair;
import io.github.dpotentt.potentclient.features.DebugScreen;
import io.github.dpotentt.potentclient.features.EffectTimers;
import io.github.dpotentt.potentclient.features.Fog;
import io.github.dpotentt.potentclient.features.Food;
import io.github.dpotentt.potentclient.features.FreeLook;
import io.github.dpotentt.potentclient.features.HeldItems;
import io.github.dpotentt.potentclient.features.HitColor;
import io.github.dpotentt.potentclient.features.Light;
import io.github.dpotentt.potentclient.features.LoadingScreen;
import io.github.dpotentt.potentclient.features.LowHealth;
import io.github.dpotentt.potentclient.features.Movement;
import io.github.dpotentt.potentclient.features.NameTags;
import io.github.dpotentt.potentclient.features.Particles;
import io.github.dpotentt.potentclient.features.ScreenParts;
import io.github.dpotentt.potentclient.features.Sky;
import io.github.dpotentt.potentclient.features.TabList;
import io.github.dpotentt.potentclient.features.TntTimer;
import io.github.dpotentt.potentclient.features.Tooltips;
import io.github.dpotentt.potentclient.features.Waypoints;
import io.github.dpotentt.potentclient.features.Zoom;
import io.github.dpotentt.potentclient.settings.SavedFile;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import org.jspecify.annotations.Nullable;

/** All features, as the player has set them. */
public final class Features {
	private static final List<Feature> ALL = new ArrayList<>();
	private static final SavedFile<FeatureFile> FILE = new SavedFile<>(PotentClient.folder().resolve("features.json"),
			FeatureFile.FORMAT, FeatureFile.class, FeatureFile::new);

	public static final LoadingScreen LOADING_SCREEN = add(new LoadingScreen());
	public static final Food FOOD = add(new Food());
	public static final EffectTimers EFFECT_TIMERS = add(new EffectTimers());
	public static final Tooltips TOOLTIPS = add(new Tooltips());
	public static final BoxPreview BOX_PREVIEW = add(new BoxPreview());
	public static final Crosshair CROSSHAIR = add(new Crosshair());
	public static final ScreenParts.Scoreboard SCOREBOARD = add(new ScreenParts.Scoreboard());
	public static final ScreenParts.BossBars BOSS_BARS = add(new ScreenParts.BossBars());
	public static final ScreenParts.Titles TITLES = add(new ScreenParts.Titles());
	public static final Chat CHAT = add(new Chat());
	public static final TabList TAB_LIST = add(new TabList());
	public static final DebugScreen DEBUG_SCREEN = add(new DebugScreen());
	public static final ScreenParts.Overlays OVERLAYS = add(new ScreenParts.Overlays());
	public static final LowHealth LOW_HEALTH = add(new LowHealth());
	public static final NameTags NAME_TAGS = add(new NameTags());

	public static final Zoom ZOOM = add(new Zoom());
	public static final FreeLook FREE_LOOK = add(new FreeLook());
	public static final Movement.Sprint SPRINT = add(new Movement.Sprint());
	public static final Movement.Sneak SNEAK = add(new Movement.Sneak());
	public static final Movement.Walk WALK = add(new Movement.Walk());
	public static final Waypoints WAYPOINTS = add(new Waypoints());
	public static final CopyPlace COPY_PLACE = add(new CopyPlace());

	public static final Light LIGHT = add(new Light());
	public static final Sky.Time SKY_TIME = add(new Sky.Time());
	public static final Sky.Weather SKY_WEATHER = add(new Sky.Weather());
	public static final Particles PARTICLES = add(new Particles());
	public static final Fog FOG = add(new Fog());
	public static final BlockOutline BLOCK_OUTLINE = add(new BlockOutline());
	public static final HitColor HIT_COLOR = add(new HitColor());
	public static final TntTimer TNT_TIMER = add(new TntTimer());
	public static final HeldItems HELD_ITEMS = add(new HeldItems());

	private static Map<String, SavedFeature> saved = read();

	private Features() {
	}

	private static <F extends Feature> F add(F feature) {
		ALL.add(feature);
		return feature;
	}

	public static List<Feature> all() {
		return Collections.unmodifiableList(ALL);
	}

	/** The keys of all features. */
	public static List<KeyMapping> keys() {
		return ALL.stream().flatMap(feature -> feature.keys().stream()).toList();
	}

	private static Map<String, SavedFeature> read() {
		Map<String, SavedFeature> found = FILE.read().features;
		if (found == null) {
			return Map.of();
		}
		SavedFeature tooltips = found.get(TOOLTIPS.id());
		if (tooltips != null && tooltips.options() != null && !found.containsKey(BOX_PREVIEW.id())) {
			// Until 2026-12-24, these options belonged to the tooltips.
			Options.restore(BOX_PREVIEW.options(), tooltips.options(), "The feature " + BOX_PREVIEW.id());
		}
		for (Feature feature : ALL) {
			SavedFeature before = found.get(feature.id());
			if (before != null) {
				Options.restore(feature.options(), before.options(), "The feature " + feature.id());
				if (before.options() != null) {
					feature.restoreMore(before.options());
				}
				feature.start(before.on());
			}
		}
		return found;
	}

	private static Map<String, SavedFeature> remember() {
		Map<String, SavedFeature> now = new LinkedHashMap<>();
		for (Feature feature : ALL) {
			@Nullable Boolean on = feature.isAtStart() ? null : feature.isOwnOn();
			var options = Options.save(Stream.concat(feature.options().stream(), feature.more().stream()).toList());
			if (on != null || options != null) {
				now.put(feature.id(), new SavedFeature(on, options));
			}
		}
		return now;
	}

	/** Writes the file, but only if something has changed. */
	public static void save() {
		Map<String, SavedFeature> now = remember();
		// Another release may know more features than this one.
		saved.forEach((id, other) -> {
			if (ALL.stream().noneMatch(feature -> feature.id().equals(id))) {
				now.put(id, other);
			}
		});
		if (!now.equals(saved)) {
			FeatureFile file = new FeatureFile();
			file.features = now;
			FILE.write(file);
			saved = now;
		}
	}

	/** Called 20 times a second, also in the menus (see MinecraftMixin). */
	public static void tick(Minecraft game) {
		if (game.player == null || game.level == null) {
			return;
		}
		for (Feature feature : ALL) {
			if (feature.isOn()) {
				feature.tick(game);
			}
		}
	}

	/** Called 20 times a second while no screen is open (see OwnKeys). */
	public static void checkKeys(Minecraft game) {
		for (Feature feature : ALL) {
			feature.checkKeys(game);
		}
	}

	/** The mouse wheel was turned (see MouseWheelMixin). @return whether that is all that should happen */
	public static boolean scroll(Minecraft game, double by) {
		return game.gui.screen() == null ? ZOOM.scroll(by) : TOOLTIPS.isOn() && TOOLTIPS.scroll(by, game.getWindow().getGuiScaledHeight());
	}
}
