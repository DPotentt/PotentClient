package io.github.dpotentt.potentclient.ui;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import io.github.dpotentt.potentclient.PotentClient;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.regex.Pattern;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.contents.TranslatableContents;

/**
 * The mod's texts. Minecraft doesn't look for language files inside mods, so every text brings its English
 * version along. A translation from a resource pack comes first.
 */
public final class Texts {
	private static final Map<String, String> ENGLISH = read();
	/** Languages have five different signs for them, and some put a space in front. */
	private static final Pattern DOTS = Pattern.compile("[\\s\\u00A0\\u200B]*(\\.\\.\\.|\\u2026|\\u22EF+|\\u2024{3})$");

	private Texts() {
	}

	/** @param key without the mod's name in front; a key that doesn't exist is shown as it is */
	public static MutableComponent of(String key, Object... values) {
		String full = PotentClient.ID + "." + key;
		return Component.translatableWithFallback(full, ENGLISH.get(full), values);
	}

	/** Whether this release has a text with that key. */
	public static boolean exists(String key) {
		return ENGLISH.containsKey(PotentClient.ID + "." + key);
	}

	/** @param otherwise what to show for a key that this release doesn't know */
	public static MutableComponent orElse(String key, String otherwise) {
		return ENGLISH.containsKey(PotentClient.ID + "." + key) ? of(key) : Component.literal(otherwise);
	}

	/** The game puts three dots behind the names of buttons that open another screen. */
	public static Component withoutDots(Component name) {
		return Component.literal(DOTS.matcher(name.getString()).replaceFirst(""));
	}

	/** What the game itself calls a text in every language, or nothing for one that isn't translated. */
	public static String key(Component text) {
		return text.getContents() instanceof TranslatableContents translatable ? translatable.getKey() : "";
	}

	/** Gives the game the texts that it doesn't have from a resource pack. */
	public static void addTo(Map<String, String> texts) {
		ENGLISH.forEach(texts::putIfAbsent);
	}

	private static Map<String, String> read() {
		try (Reader file = new InputStreamReader(PotentClient.resource("lang/en_us.json"), StandardCharsets.UTF_8)) {
			return new Gson().fromJson(file, new TypeToken<Map<String, String>>() { });
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}
}
