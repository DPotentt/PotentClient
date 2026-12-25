package io.github.dpotentt.potentclient.hud;

import java.util.Map;
import org.jspecify.annotations.Nullable;

/** What is in the file with the layout: the elements by their ids, from the lowest to the uppermost. */
public final class HudFile {
	public static final int FORMAT = 1;

	@Nullable Map<String, SavedElement> elements = Map.of();
}
