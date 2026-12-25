package io.github.dpotentt.potentclient.ui.hub;

import io.github.dpotentt.potentclient.feature.Features;
import io.github.dpotentt.potentclient.feature.Tint;
import io.github.dpotentt.potentclient.features.Waypoint;
import io.github.dpotentt.potentclient.ui.Texts;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.widget.ActionRow;
import io.github.dpotentt.potentclient.ui.widget.ColorRow;
import io.github.dpotentt.potentclient.ui.widget.Heading;
import io.github.dpotentt.potentclient.ui.widget.NameRow;
import io.github.dpotentt.potentclient.ui.widget.Row;
import io.github.dpotentt.potentclient.ui.widget.TextRow;
import io.github.dpotentt.potentclient.ui.widget.ToggleRow;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/** The waypoints of this world, and everything that can be changed about them. */
final class WaypointRows {
	private WaypointRows() {
	}

	/** @param back all lines of the page that these are on */
	static List<Row> all(Hub hub, Supplier<List<Row>> back) {
		List<Row> rows = new ArrayList<>();
		rows.add(new Heading(Texts.of("waypoints.here")));
		if (Minecraft.getInstance().level == null) {
			rows.add(new TextRow(Texts.of("waypoints.no_world"), 0));
			return rows;
		}
		if (Features.WAYPOINTS.here().isEmpty()) {
			rows.add(new TextRow(Texts.of("waypoints.none"), 0));
		}
		for (Waypoint place : Features.WAYPOINTS.here()) {
			ActionRow row = new ActionRow(Component.literal(place.name), Icon.PENCIL, input -> hub.changeDetails(one(hub, place, back)));
			row.hint(where(place));
			rows.add(row);
		}
		rows.add(new ActionRow(Texts.of("waypoints.add"), Icon.PLUS, input -> {
			Waypoint place = Features.WAYPOINTS.add();
			if (place != null) {
				hub.changeDetails(one(hub, place, back));
			}
		}));
		return rows;
	}

	private static Component where(Waypoint place) {
		String dimension = place.dimension.substring(place.dimension.indexOf(':') + 1).replace('_', ' ');
		return Component.literal(place.x + ", " + place.y + ", " + place.z + " · " + dimension);
	}

	/** What can be typed or chosen about a place. @param name what it is called if nothing is typed */
	static void addFields(List<Row> rows, Waypoint place, String name, Runnable changed) {
		rows.add(new NameRow(Texts.of("waypoints.name"), () -> place.name, text -> {
			place.name = text;
			changed.run();
		}).orElse(() -> name));
		rows.add(new NameRow(Texts.of("waypoints.symbol"), () -> place.symbol == null ? "" : place.symbol, text -> {
			// What makes an emoji colourful elsewhere would be a letter of its own here.
			place.symbol = text.replace("\uFE0F", "").strip();
			changed.run();
		}).upTo(2).orElse(() -> place.name.isBlank() ? Waypoint.initials(name) : place.letters()));
		rows.add(new EmojiRow(Texts.of("waypoints.emoji"), place::letters, emoji -> {
			place.symbol = emoji;
			changed.run();
		}));
		rows.add(coordinate("X", place.x, x -> {
			place.x = x;
			changed.run();
		}));
		rows.add(coordinate("Y", place.y, y -> {
			place.y = y;
			changed.run();
		}));
		rows.add(coordinate("Z", place.z, z -> {
			place.z = z;
			changed.run();
		}));
		rows.add(new ColorRow(Texts.of("option.color"), () -> new Tint(place.color, false), tint -> {
			place.color = tint.color() | 0xFF000000;
			changed.run();
		}));
	}

	/** While it is empty or only has a minus, the place stays where it was. */
	private static Row coordinate(String name, int start, IntConsumer change) {
		String[] typed = {Integer.toString(start)};
		int[] last = {start};
		return new NameRow(Component.literal(name), () -> typed[0], text -> {
			typed[0] = text;
			if (text.matches("-?\\d+")) {
				last[0] = Integer.parseInt(text);
				change.accept(last[0]);
			}
		}).upTo(9).onlyIf(text -> text.matches("-?\\d*")).orElse(() -> Integer.toString(last[0]));
	}

	private static List<Row> one(Hub hub, Waypoint place, Supplier<List<Row>> back) {
		List<Row> rows = new ArrayList<>();
		rows.add(new ActionRow(Texts.of("waypoints.back"), Icon.BACK, input -> hub.changeDetails(back.get())));
		rows.add(new TextRow(where(place), place.color));
		addFields(rows, place, "", Features.WAYPOINTS::save);
		rows.add(new ToggleRow(Texts.of("waypoints.shown"), () -> place.shown, () -> {
			place.shown = !place.shown;
			Features.WAYPOINTS.save();
		}));
		rows.add(new ActionRow(Texts.of("waypoints.remove"), Icon.CLOSE, input -> {
			Features.WAYPOINTS.remove(place);
			hub.changeDetails(back.get());
		}));
		return rows;
	}
}
