package io.github.dpotentt.potentclient.modules;

import io.github.dpotentt.potentclient.modules.Node.Kind;
import io.github.dpotentt.potentclient.ui.draw.Theme;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Util;

/** Everything about how the game looks that modules can change. The list for the AI is in shared/src/modules/pieces.json. */
public final class Looks {
	private static final Map<String, Look> ALL = new LinkedHashMap<>();
	private static final List<Look> USED = new ArrayList<>();
	/** The world has to be built again for the colours of water and plants, so that happens at most so often. */
	private static final int REBUILD = 3000;

	public static final Look SKY = color("world.sky");
	public static final Look FOG = color("world.fog");
	public static final Look WATER_FOG = color("world.water_fog");
	public static final Look CLOUDS = color("world.clouds");
	public static final Look SUNRISE = color("world.sunrise");
	public static final Look STARS = number("world.stars");
	public static final Look LIGHT = color("world.light");
	public static final Look WATER = color("world.water");
	public static final Look GRASS = color("world.grass");
	public static final Look LEAVES = color("world.leaves");
	public static final Look GLINT = color("world.glint");

	public static final Look HEARTS = color("gui.hearts");
	public static final Look ABSORPTION = color("gui.absorption");
	public static final Look HEART_BACKGROUND = color("gui.heart_background");
	public static final Look FOOD = color("gui.food");
	public static final Look ARMOR = color("gui.armor");
	public static final Look AIR = color("gui.air");
	public static final Look XP_BAR = color("gui.xp_bar");
	public static final Look XP_NUMBER = color("gui.xp_number");
	public static final Look HOTBAR = color("gui.hotbar");
	public static final Look HOTBAR_SELECTION = color("gui.hotbar_selection");
	public static final Look CROSSHAIR = color("gui.crosshair");
	public static final Look BUTTONS = color("gui.buttons");
	public static final Look INVENTORY = color("gui.inventory");
	public static final Look INVENTORY_TITLE = color("gui.inventory_title");
	public static final Look TOOLTIP = color("gui.tooltip");
	public static final Look TOOLTIP_LINE = color("gui.tooltip_line");
	public static final Look BOSS_BAR = color("gui.boss_bar");
	public static final Look TOASTS = color("gui.toasts");

	private static final Look ACCENT = color("menu.accent");
	private static final Look BACKGROUND = color("menu.background");
	private static final Look TEXT = color("menu.text");

	private static boolean world;
	private static boolean gui;
	private static boolean plants;
	private static int builtFor;
	private static long builtAt;

	static {
		ParticleLook.addGroups(ALL);
	}

	private Looks() {
	}

	private static Look color(String id) {
		return add(new Look(id, Kind.COLOR));
	}

	private static Look number(String id) {
		return add(new Look(id, Kind.NUMBER));
	}

	private static Look add(Look look) {
		ALL.put(look.id, look);
		return look;
	}

	static Look find(String id) {
		Look look = ALL.containsKey(id) ? ALL.get(id) : ParticleLook.single(id);
		if (look == null) {
			throw new ModuleException("there is no look " + id);
		}
		return look;
	}

	static java.util.Set<String> ids() {
		return ALL.keySet();
	}

	/** Gives all looks to the modules that are on. The last one wins. */
	static void use(List<Module> modules) {
		List<Look> all = new ArrayList<>(ALL.values());
		all.addAll(ParticleLook.singles());
		all.forEach(look -> look.set(null, null));
		for (Module module : modules) {
			module.looks().forEach((id, node) -> find(id).set(node, module));
		}
		USED.clear();
		all.stream().filter(Look::isUsed).forEach(USED::add);
		if (USED.isEmpty()) {
			// Nobody asks any more, so what was there last has to go now.
			update();
		}
	}

	/** Called before every picture. */
	static void update() {
		boolean anyWorld = false;
		boolean anyGui = false;
		boolean anyParticles = false;
		for (Look look : USED) {
			look.update();
			anyWorld |= look.on() && look.id.startsWith("world.");
			anyGui |= look.on() && look.id.startsWith("gui.");
			anyParticles |= look.on() && look.id.startsWith("particles.");
		}
		world = anyWorld;
		gui = anyGui;
		Theme.set(ACCENT.on() ? ACCENT.color() : 0, BACKGROUND.on() ? BACKGROUND.color() : 0, TEXT.on() ? TEXT.color() : 0);
		ParticleLook.found(anyParticles);
		Glint.show(GLINT.or(0));
		plants = WATER.on() || GRASS.on() || LEAVES.on();
		int wanted = plants ? 31 * (31 * WATER.or(0) + GRASS.or(0)) + LEAVES.or(0) : 0;
		if (wanted != builtFor && Util.getMillis() - builtAt > REBUILD) {
			builtFor = wanted;
			builtAt = Util.getMillis();
			Minecraft game = Minecraft.getInstance();
			if (game.level != null) {
				game.level.clearTintCaches();
				game.levelExtractor.allChanged();
			}
		}
	}

	/** Whether something still has to become as it was. That can take a moment after the last module is off. */
	static boolean isLeft() {
		return builtFor != 0 || Glint.isShown();
	}

	/** Whether something about the world is changed. Asked before the parts, because it is quicker. */
	public static boolean world() {
		return world;
	}

	public static boolean gui() {
		return gui;
	}

	public static boolean plants() {
		return plants;
	}
}
