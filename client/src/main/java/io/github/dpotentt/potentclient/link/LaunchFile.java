package io.github.dpotentt.potentclient.link;

import com.google.gson.FieldNamingPolicy;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import org.jspecify.annotations.Nullable;

/**
 * What the launcher tells the mod: it writes this file right before it starts the game, and again when
 * its settings change while the game runs.
 *
 * @param modVersion the version of the mod that came with the launcher
 * @param accounts   where the launcher can be asked about accounts, if it can
 */
public record LaunchFile(
		String launcherVersion, String modVersion, LauncherSettings settings, AccountLine.@Nullable Address accounts) {
	/** Raised, here and in the launcher, when an older reader would misunderstand the file. */
	public static final int FORMAT = 1;

	static final Gson GSON = new GsonBuilder()
			.setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES)
			.setPrettyPrinting()
			.create();

	/**
	 * @throws OtherFormatException if the launcher is from a release that this mod doesn't understand
	 * @throws JsonParseException   if it isn't a launch file at all
	 */
	public static LaunchFile parse(String json) throws OtherFormatException {
		LaunchFile file;
		try {
			JsonObject object = JsonParser.parseString(json).getAsJsonObject();
			int format = object.get("format").getAsInt();
			if (format != FORMAT) {
				throw new OtherFormatException(format);
			}
			file = GSON.fromJson(object, LaunchFile.class);
		} catch (IllegalStateException | NullPointerException | NumberFormatException e) {
			throw new JsonParseException("not a launch file", e);
		}
		if (file.launcherVersion == null || file.modVersion == null || file.settings == null
				|| file.settings.preset() == null || file.settings.graphics() == null
				|| file.accounts != null && file.accounts.password() == null) {
			throw new JsonParseException("the launch file is incomplete");
		}
		return file;
	}

	/** The launcher and the mod are from releases that are too far apart. */
	public static final class OtherFormatException extends Exception {
		private static final long serialVersionUID = 1;

		OtherFormatException(int format) {
			super("the launcher writes format " + format + ", this mod reads format " + FORMAT);
		}
	}
}
