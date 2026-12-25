package io.github.dpotentt.potentclient.features;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.dpotentt.potentclient.OwnKeys;
import io.github.dpotentt.potentclient.PotentClient;
import io.github.dpotentt.potentclient.feature.Feature;
import io.github.dpotentt.potentclient.feature.Option;
import io.github.dpotentt.potentclient.feature.Options;
import io.github.dpotentt.potentclient.settings.SavedFile;
import io.github.dpotentt.potentclient.ui.Texts;
import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.GameText;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.hub.Hub;
import io.github.dpotentt.potentclient.ui.hub.WaypointScreen;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/** Places in the world that stay visible from everywhere. Each world and each server has its own. */
public final class Waypoints extends Feature {
	/** What is in the file. */
	static final class Saved {
		static final int FORMAT = 1;

		@Nullable Map<String, List<Waypoint>> worlds = new LinkedHashMap<>();
	}

	private static final int[] COLORS = {0xFFC084FC, 0xFF60A5FA, 0xFF4ADE80, 0xFFFACC15, 0xFFFB923C, 0xFFF472B6, 0xFF22D3EE};
	/** When the name and the distance are below a waypoint. */
	enum Label {
		LOOKED_AT, ALWAYS
	}

	/** Of a line below it. */
	private static final float HEIGHT = 10;
	private static final int SIGN = 13;
	/** What is behind the letters. */
	private static final int GROUND = 0x80000000;
	/** The two that are needed most are our own, because the game's are small or hard to tell. Each letter is a pixel. */
	private static final Map<String, String[]> PICTURES = Map.of(Waypoint.SKULL, new String[] {
			".#######.",
			"#########",
			"#..###..#",
			"#..###..#",
			"####.####",
			".#######.",
			"..#.#.#..",
			"..#.#.#.."
	}, "\uD83C\uDFE0", new String[] {
			"....#....",
			"...###...",
			"..#####..",
			".#######.",
			"#########",
			".#######.",
			".##...##.",
			".##...##.",
			".##...##."
	});

	private final KeyMapping key = this.key("waypoint", InputConstants.KEY_B);
	private final KeyMapping quickKey = this.key("waypoint_quick", OwnKeys.NONE);
	private final KeyMapping listKey = this.key("waypoint_list", InputConstants.KEY_U);
	private final Option.Choice<Label> label = this.options.choice("waypoint_label", Label.LOOKED_AT);
	private final Option.Switch deaths = this.options.onOff("waypoint_death", true);
	private final Option.Switch distances = this.options.onOff("waypoint_distance", true);
	private final Option.Range farthest = this.options.number("waypoint_farthest", 0, 0, 5000, 100, value ->
			value == 0 ? Texts.of("option.waypoint_farthest.any") : Options.blocks(value));
	private final Option.Range size = this.options.number("waypoint_size", 1, 0.6f, 2, 0.1f, Options::percent);

	private final SavedFile<Saved> file = new SavedFile<>(PotentClient.folder().resolve("waypoints.json"), Saved.FORMAT, Saved.class, Saved::new);
	private @Nullable Map<String, List<Waypoint>> worlds;
	private @Nullable Object connection;
	private String world = "";
	private boolean wasAlive;

	public Waypoints() {
		super("waypoints", Group.PLAYING, Icon.PIN, true);
	}

	/** @return a name for the world or the server that the player is in, or nothing if there is none */
	private @Nullable String world() {
		Minecraft game = Minecraft.getInstance();
		if (game.level == null || game.getConnection() == null) {
			return null;
		}
		if (this.connection != game.getConnection()) {
			this.connection = game.getConnection();
			ServerData server = game.getCurrentServer();
			var own = game.getSingleplayerServer();
			this.world = own != null ? "world:" + own.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().getFileName()
					: server != null ? "server:" + server.ip : "server:";
		}
		return this.world;
	}

	private Map<String, List<Waypoint>> worlds() {
		if (this.worlds == null) {
			this.worlds = new LinkedHashMap<>();
			Map<String, List<Waypoint>> saved = this.file.read().worlds;
			if (saved != null) {
				saved.forEach((world, places) -> {
					if (places != null) {
						this.worlds.put(world, new ArrayList<>(places.stream().filter(Objects::nonNull).toList()));
					}
				});
			}
		}
		return this.worlds;
	}

	/** @return those of this world, in the order in which they were made */
	public List<Waypoint> here() {
		String world = this.world();
		return world == null ? List.of() : Collections.unmodifiableList(this.worlds().getOrDefault(world, List.of()));
	}

	public void save() {
		Saved saved = new Saved();
		saved.worlds = this.worlds();
		this.file.write(saved);
	}

	public void remove(Waypoint place) {
		this.worlds().values().forEach(places -> places.remove(place));
		this.worlds().values().removeIf(List::isEmpty);
		this.save();
	}

	private static String dimension(Minecraft game) {
		return game.level.dimension().identifier().toString();
	}

	/** Makes one where the player is, without asking for a name. */
	public @Nullable Waypoint add() {
		if (this.world() == null) {
			return null;
		}
		Waypoint place = this.draft();
		this.put(place);
		return place;
	}

	/** @return one where the player is, which isn't among the others yet */
	public Waypoint draft() {
		Minecraft game = Minecraft.getInstance();
		BlockPos at = game.player.blockPosition();
		Waypoint place = new Waypoint();
		place.dimension = dimension(game);
		place.x = at.getX();
		place.y = at.getY();
		place.z = at.getZ();
		place.color = COLORS[this.here().size() % COLORS.length];
		return place;
	}

	/** Adds it to this world, and gives it a name if it has none. @return whether there still is a world */
	public boolean put(Waypoint place) {
		String world = this.world();
		if (world == null) {
			return false;
		}
		place.name = place.name.strip();
		if (place.name.isEmpty()) {
			place.name = this.nextName();
		}
		this.worlds().computeIfAbsent(world, none -> new ArrayList<>()).add(place);
		this.save();
		return true;
	}

	private int nextNumber() {
		int number = 1;
		while (this.isTaken(name(number))) {
			number++;
		}
		return number;
	}

	/** @return what the next one is called if the player doesn't say anything else */
	public String nextName() {
		return name(this.nextNumber());
	}

	private static String name(int number) {
		return Texts.of("waypoint.name", number).getString();
	}

	private boolean isTaken(String name) {
		return this.here().stream().anyMatch(place -> name.equals(place.name));
	}

	@Override
	protected void checkKeys(Minecraft game) {
		while (this.quickKey.consumeClick()) {
			Waypoint place = this.isOn() ? this.add() : null;
			if (place != null) {
				Say.above(Texts.of("say.waypoint", place.name));
			}
		}
		while (this.key.consumeClick()) {
			if (this.isOn() && this.world() != null) {
				game.gui.setScreen(new WaypointScreen(this.draft()));
			}
		}
		while (this.listKey.consumeClick()) {
			if (this.isOn()) {
				game.gui.setScreen(Hub.ofWaypoints());
			}
		}
	}

	@Override
	protected void tick(Minecraft game) {
		boolean alive = !game.player.isDeadOrDying();
		String world = this.world();
		if (this.wasAlive && !alive && this.deaths.on() && world != null) {
			List<Waypoint> places = this.worlds().get(world);
			if (places != null) {
				places.removeIf(place -> place.death);
			}
			Waypoint place = this.draft();
			place.name = Texts.of("waypoint.death").getString();
			place.symbol = Waypoint.SKULL;
			place.death = true;
			place.color = 0xFFF87171;
			this.put(place);
		}
		this.wasAlive = alive;
	}

	/** Called for every picture with a world. */
	public void draw(GuiGraphicsExtractor graphics) {
		List<Waypoint> places = this.here();
		Minecraft game = Minecraft.getInstance();
		if (places.isEmpty() || game.gui.hud.isHidden() || game.player == null) {
			return;
		}
		String dimension = dimension(game);
		Vec3 eye = game.gameRenderer.mainCamera().position();
		Canvas canvas = Canvas.of(graphics);
		// The nearest ones are on top of the others.
		places.stream().filter(place -> place.shown && dimension.equals(place.dimension))
				.sorted((one, other) -> Double.compare(other.middle().distanceToSqr(eye), one.middle().distanceToSqr(eye)))
				.forEach(place -> this.draw(canvas, game, place, eye));
	}

	private void draw(Canvas canvas, Minecraft game, Waypoint place, Vec3 eye) {
		double distance = place.middle().distanceTo(eye);
		if (this.farthest.get() > 0 && distance > this.farthest.get() || distance < 1.5) {
			return;
		}
		// From -1 to 1 across the whole screen. What is behind the camera comes out with a depth above 1.
		Vec3 at = game.gameRenderer.projectPointToScreen(place.middle());
		if (at.z > 1 || Math.abs(at.x) > 1.1 || Math.abs(at.y) > 1.1) {
			return;
		}
		int width = canvas.graphics().guiWidth();
		int height = canvas.graphics().guiHeight();
		float x = (float) (at.x + 1) / 2 * width;
		float y = (float) (1 - at.y) / 2 * height;
		// Whole pixels of the screen, so that the letters stay sharp.
		float size = Math.max(1, Math.round(this.size.get() * canvas.scale())) / canvas.scale();
		canvas.move(x, y);
		float before = canvas.zoom(0, 0, size);

		boolean looks = Math.abs(x - width / 2f) < 40 * size && Math.abs(y - height / 2f) < 20 * size;
		float below = drawSign(canvas, place.letters(), place.color, 0, 0) / 2 + 1;
		if (looks || this.label.get() == Label.ALWAYS) {
			this.drawLabel(canvas, place, distance, below, looks ? 1 : 0.8f);
		}
		canvas.zoomBack(before);
		canvas.moveBack();
	}

	/** The name, and how far it is below that. @param top where there is room for it */
	private void drawLabel(Canvas canvas, Waypoint place, double distance, float top, float opacity) {
		float y = top;
		if (!place.name.isBlank()) {
			drawLine(canvas, Component.literal(place.name), y, Palette.WHITE, opacity);
			y += HEIGHT;
		}
		if (this.distances.on()) {
			drawLine(canvas, Texts.of("unit.blocks", Math.round(distance)), y, 0xFFBBBBBB, opacity);
		}
	}

	private static void drawLine(Canvas canvas, Component text, float top, int color, float opacity) {
		float width = GameText.width(text);
		canvas.fill(-width / 2 - 2, top, width + 4, HEIGHT, Palette.fade(GROUND, opacity));
		GameText.centered(canvas, text, 0, top + HEIGHT / 2, Palette.fade(color, opacity), true);
	}

	/** The letters or the picture that stand for a place, in its colour. @param x and y of the middle @return how high all of it is */
	public static float drawSign(Canvas canvas, String letters, int tint, float x, float y) {
		int color = tint | 0xFF000000;
		if (GameText.isPicture(letters)) {
			float side = Math.max(SIGN, GameText.pictureSize(canvas) + 3);
			canvas.fill(x - side / 2, y - side / 2, side, side, GROUND);
			drawPicture(canvas, letters, x, y, color);
			return side;
		}
		Component text = Component.literal(letters);
		float width = Math.max(SIGN, GameText.width(text) + 6);
		canvas.fill(x - width / 2, y - SIGN / 2f, width, SIGN, GROUND);
		GameText.centered(canvas, text, x, y, color, true);
		return SIGN;
	}

	/** An emoji, one of our own or as the game's letters have it. */
	public static void drawPicture(Canvas canvas, String picture, float x, float y, int color) {
		String[] own = PICTURES.get(picture);
		if (own == null) {
			GameText.picture(canvas, Component.literal(picture), x, y, color);
			return;
		}
		float left = x - own[0].length() / 2f;
		float top = y - own.length / 2f;
		for (int line = 0; line < own.length; line++) {
			String pixels = own[line];
			for (int from = pixels.indexOf('#'); from >= 0; ) {
				int to = pixels.indexOf('.', from);
				to = to < 0 ? pixels.length() : to;
				canvas.fill(left + from, top + line, to - from, 1, color);
				from = pixels.indexOf('#', to);
			}
		}
	}
}
