package io.github.dpotentt.potentclient.feature;

import com.google.gson.JsonPrimitive;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * What the player has changed about a feature.
 *
 * @param on      nothing if it is as in the beginning
 * @param options only those that are changed
 */
record SavedFeature(@Nullable Boolean on, @Nullable Map<String, JsonPrimitive> options) {
}
