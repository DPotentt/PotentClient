package io.github.dpotentt.potentclient.feature;

import java.util.Map;
import org.jspecify.annotations.Nullable;

/** What is in the file with the features, by their ids. */
final class FeatureFile {
	static final int FORMAT = 1;

	@Nullable Map<String, SavedFeature> features = Map.of();
}
