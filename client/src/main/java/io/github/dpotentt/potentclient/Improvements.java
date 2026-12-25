package io.github.dpotentt.potentclient;

import java.util.List;
import java.util.Set;
import net.fabricmc.loader.api.FabricLoader;
import org.jspecify.annotations.Nullable;

/**
 * What Potent Client does instead of the game when it draws the world. {@code -Dpotent.improvements=vanilla} leaves everything to the game.
 * For development, {@code groups,lists} chooses single parts, and {@code usual,check} adds one to those that are always on.
 */
public final class Improvements {
	/** Mods that draw the world in their own way, so there is nothing left of the game's that could be improved. */
	private static final List<String> RENDERERS = List.of("sodium", "vulkanmod", "canvas");
	/** Everything that has proved faster: {@code benchmarks/results/2026-12-24-terrain.md}. */
	private static final String USUAL = "mesher,colours,groups,culling,lists,view,unseen,cores", NONE = "vanilla";
	private static final Set<String> CHOSEN = Set.copyOf(List.of(System.getProperty("potent.improvements", "usual").replace("usual", USUAL).split(",")));

	/** One of these mods, or null if there is none. */
	public static final @Nullable String OTHER_RENDERER = RENDERERS.stream().filter(FabricLoader.getInstance()::isModLoaded).findFirst().orElse(null);

	private Improvements() {
	}

	/** Whether the game's code for the world stays as it is. So another mod that doesn't get along with our changes can still be used. */
	static boolean areOff() {
		return OTHER_RENDERER != null || CHOSEN.equals(Set.of(NONE));
	}

	/** For parts that change how the world is drawn. */
	public static boolean isChosen(String name) {
		return OTHER_RENDERER == null && isWanted(name);
	}

	/** For parts that don't care who draws the world. */
	public static boolean isWanted(String name) {
		return CHOSEN.contains(name);
	}
}
