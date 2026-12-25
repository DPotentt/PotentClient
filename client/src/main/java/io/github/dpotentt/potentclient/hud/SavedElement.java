package io.github.dpotentt.potentclient.hud;

import com.google.gson.JsonPrimitive;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/** Everything that the player has decided about one element. Both parts can be missing in a file. */
public record SavedElement(@Nullable Spot spot, @Nullable Map<String, JsonPrimitive> options) {
}
