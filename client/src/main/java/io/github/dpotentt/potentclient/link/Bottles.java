package io.github.dpotentt.potentclient.link;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Whose bottle is filled, and with what: the players who have Potent+. The launcher writes it into a file and keeps that up
 * to date. The game itself doesn't ask anybody.
 *
 * @param everybody every bottle is filled
 * @param members   the place of the colour in {@link #COLOURS}, by the player's id without dashes
 */
public record Bottles(boolean everybody, Map<String, Integer> members) {
	/** Raised, here and in the launcher, when an older reader would misunderstand the file. */
	private static final int FORMAT = 1;
	/** In the order of the letters in the font {@code icons}. Both come from shared/src/plus.rs, see tools/flasks.py. */
	static final List<String> COLOURS = List.of("purple", "blue", "green", "pink", "orange", "red", "gold", "diamond");

	static final Bottles EMPTY = new Bottles(false, Map.of());

	/** @throws JsonParseException if this mod doesn't understand it */
	static Bottles parse(String json) {
		try {
			JsonObject file = JsonParser.parseString(json).getAsJsonObject();
			if (file.get("format").getAsInt() != FORMAT) {
				throw new JsonParseException("another format");
			}
			Map<String, Integer> members = new HashMap<>();
			for (Map.Entry<String, JsonElement> member : file.getAsJsonObject("members").entrySet()) {
				// A colour that is newer than this mod is shown as the first one.
				members.put(member.getKey(), Math.max(0, COLOURS.indexOf(member.getValue().getAsString())));
			}
			return new Bottles(file.get("everybody").getAsBoolean(), Map.copyOf(members));
		} catch (IllegalStateException | NullPointerException | NumberFormatException | UnsupportedOperationException e) {
			throw new JsonParseException("not a file about bottles", e);
		}
	}

	/** @return 0 for an empty one, or 1 and more for the colours */
	public int of(UUID player) {
		Integer colour = this.members.isEmpty() ? null : this.members.get(player.toString().replace("-", ""));
		return colour != null ? colour + 1 : this.everybody ? 1 : 0;
	}
}
