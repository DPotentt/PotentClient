package io.github.dpotentt.potentclient.gametest;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.ItemContainerContents;
import static io.github.dpotentt.potentclient.gametest.Steps.check;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.dpotentt.potentclient.PotentClient;
import io.github.dpotentt.potentclient.feature.Feature;
import io.github.dpotentt.potentclient.feature.Features;
import io.github.dpotentt.potentclient.feature.Option;
import io.github.dpotentt.potentclient.features.Waypoint;
import io.github.dpotentt.potentclient.features.Waypoints;
import io.github.dpotentt.potentclient.hud.HudItem;
import io.github.dpotentt.potentclient.hud.PotentHud;
import io.github.dpotentt.potentclient.performance.Performance;
import io.github.dpotentt.potentclient.performance.Report;
import io.github.dpotentt.potentclient.ui.hub.Hub;
import io.github.dpotentt.potentclient.ui.hub.WaypointScreen;
import java.util.List;
import java.util.function.Function;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** Whether the features do what they say, in a real world. */
public final class FeaturesTest extends GameTest {
	private static final int[] SIZE = {1280, 720, 2};

	@Override
	protected void run() {
		this.steps.size(SIZE);
		this.enterWorld();
		this.context.waitFor(game -> game.player.onGround(), 200);
		Stage.command(this.context, "execute at @p run fill ~-20 ~-1 ~-20 ~20 ~-1 ~20 stone");
		Stage.command(this.context, "execute at @p run fill ~-20 ~ ~-20 ~20 ~5 ~20 air");
		Stage.command(this.context, "gamemode survival @a");
		this.onlyHasRealKeys();
		this.measures();
		this.zooms();
		this.looksAround();
		this.moves();
		this.changesTheSky();
		this.leavesOutParticles();
		this.showsBoxes();
		this.remembersPlaces();
		this.tellsWhoPlays();
		this.everyOptionWorks();
		this.context.runOnClient(game -> {
			Features.all().forEach(Feature::reset);
			Features.save();
		});
		this.leaveWorld();
	}

	private <T> T ask(Function<Minecraft, T> question) {
		return this.context.computeOnClient(question::apply);
	}

	@SuppressWarnings("unchecked")
	private static <O extends Option<?>> O option(Feature feature, String key) {
		return (O) feature.options().stream().filter(option -> option.key().equals(key)).findFirst().orElseThrow();
	}

	private static <E extends Enum<E>> void choose(Feature feature, String key, String value) {
		Option.Choice<E> choice = option(feature, key);
		choice.set(choice.values().stream().filter(one -> one.name().equals(value)).findFirst().orElseThrow());
		feature.changed();
	}

	/** @return where something far away on the right is on the screen: the closer it is, the further it is from the middle */
	private double closeness() {
		return this.ask(game -> {
			Vec3 to = game.player.getEyePosition().add(Vec3.directionFromRotation(game.player.getXRot(), game.player.getYRot() + 5).scale(50));
			return Math.abs(game.gameRenderer.projectPointToScreen(to).x);
		});
	}

	/** The tests use a pretend keyboard. The real one makes the game crash if a key has a number that doesn't exist. */
	private void onlyHasRealKeys() {
		this.context.runOnClient(game -> {
			for (KeyMapping key : game.options.keyMappings) {
				InputConstants.Key first = key.getDefaultKey();
				check(first.equals(InputConstants.UNKNOWN) || first.getValue() >= 0, key.getName() + " has a real key or none, and not " + first.getName());
			}
			KeyMapping saved = Features.WALK.keys().getFirst();
			saved.setKey(InputConstants.getKey("key.keyboard.-1"));
			game.options.save();
			game.options.load();
			check(saved.isUnbound(), "a wrong key from an older version of the mod is none");
		});
	}

	/** The page about performance: only what happens while playing counts. */
	private void measures() {
		HudItem graph = PotentHud.layout().find(PotentClient.id("frame_graph"));
		this.context.runOnClient(game -> {
			graph.spot(graph.spot().shown(true));
			Performance.clear();
		});
		this.context.waitTicks(260);
		this.steps.screenshot("frame-graph", SIZE);
		Report report = this.ask(Performance::report);
		check(report.isEnough() && report.summary().seconds() > 5, "a report about more than " + report.summary().seconds() + " seconds");
		check(report.used() != null && report.used().drawing() > 0 && report.used().memory() > 1 << 20, "it knows what the game uses");
		check(report.card() > 0, "the graphics card tells how long it takes");
		System.out.println(report.text());
		this.context.setScreen(() -> new Hub(null, Hub.Place.PERFORMANCE));
		int frames = this.ask(game -> Performance.frames().count());
		this.context.waitTicks(30);
		check(frames == this.ask(game -> Performance.frames().count()), "a menu isn't playing");
		this.steps.screenshot("performance", SIZE);
		this.steps.clickRow("Start again");
		this.context.waitTicks(3);
		check(!this.ask(Performance::report).isEnough(), "everything is forgotten");
		this.steps.screenshot("performance-empty", SIZE);
		this.context.setScreen(() -> null);
		this.context.runOnClient(game -> graph.spot(graph.spot().shown(false)));
	}

	private void zooms() {
		double before = this.closeness();
		this.context.getInput().holdKey(InputConstants.KEY_C);
		this.context.waitTicks(20);
		double after = this.closeness();
		check(Math.abs(after / before - 4) < 0.1, "zooming makes everything 4 times as big, and not " + after / before);
		int slot = this.ask(game -> game.player.getInventory().getSelectedSlot());
		this.context.getInput().scroll(1);
		this.context.waitTicks(20);
		double further = this.closeness();
		check(Math.abs(further / before - 5) < 0.15, "the wheel zooms further, to 5 and not " + further / before);
		check(slot == this.ask(game -> game.player.getInventory().getSelectedSlot()), "the wheel doesn't change the slot meanwhile");
		this.context.getInput().releaseKey(InputConstants.KEY_C);
		this.context.waitTicks(20);
		check(Math.abs(this.closeness() - before) < 1e-4, "everything is as before afterwards");
	}

	private void looksAround() {
		this.context.runOnClient(game -> Features.FREE_LOOK.turn(true));
		float yaw = this.ask(game -> game.player.getYRot());
		this.context.getInput().holdKey(InputConstants.KEY_LALT);
		this.context.waitTicks(3);
		check(this.ask(game -> game.options.getCameraType()) == CameraType.THIRD_PERSON_BACK, "free look is from behind");
		check(this.ask(game -> Features.FREE_LOOK.hasTheMouse()), "the mouse only turns the camera");
		this.context.runOnClient(game -> Features.FREE_LOOK.turn(600, 0));
		this.context.waitTicks(3);
		float camera = this.ask(game -> game.gameRenderer.mainCamera().yRot());
		check(Math.abs(camera - yaw - 90) < 0.5, "the camera has turned by 90 degrees, from " + yaw + " to " + camera);
		check(this.ask(game -> game.player.getYRot()) == yaw, "the player hasn't turned");
		this.context.getInput().releaseKey(InputConstants.KEY_LALT);
		this.context.waitTicks(3);
		check(this.ask(game -> game.options.getCameraType()) == CameraType.FIRST_PERSON, "the view is as before afterwards");
		this.context.runOnClient(game -> Features.FREE_LOOK.turn(false));
	}

	private void moves() {
		this.context.runOnClient(game -> {
			Features.SPRINT.turn(true);
			Features.SNEAK.turn(true);
			Features.WALK.turn(true);
			Features.WALK.keys().getFirst().setKey(InputConstants.getKey("key.keyboard.j"));
			Features.SNEAK.keys().getFirst().setKey(InputConstants.getKey("key.keyboard.k"));
			KeyMapping.resetMapping();
		});
		double before = this.ask(game -> game.player.getZ());
		this.context.getInput().pressKey(InputConstants.KEY_J);
		this.context.waitTicks(15);
		check(this.ask(game -> game.player.isSprinting()), "the player runs without a key");
		double after = this.ask(game -> game.player.getZ());
		check(Math.abs(after - before) > 1.5, "the player walks without a key");
		this.context.getInput().holdKeyFor(InputConstants.KEY_S, 2);
		this.context.waitTicks(15);
		check(this.ask(game -> game.player.getDeltaMovement().horizontalDistance()) < 0.01, "a key stops it");

		this.context.getInput().pressKey(InputConstants.KEY_K);
		this.context.waitTicks(5);
		check(this.ask(game -> game.player.isShiftKeyDown()), "the player sneaks after one press");
		check(this.ask(FeaturesTest::server).isShiftKeyDown(), "the server knows that");
		this.context.getInput().pressKey(InputConstants.KEY_K);
		this.context.waitTicks(5);
		check(!this.ask(game -> game.player.isShiftKeyDown()), "another press ends it");
		this.context.getInput().holdKey(InputConstants.KEY_LSHIFT);
		this.context.waitTicks(5);
		this.context.setScreen(() -> new ChatScreen("", false));
		this.context.getInput().releaseKey(InputConstants.KEY_LSHIFT);
		this.context.waitTicks(5);
		check(this.ask(game -> game.player.isShiftKeyDown()), "the player goes on sneaking in the chat");
		this.context.setScreen(() -> null);
		this.context.waitTicks(5);
		check(!this.ask(game -> game.player.isShiftKeyDown()), "and stops when it closes without the key");
		this.context.runOnClient(game -> {
			for (Feature feature : List.of(Features.SPRINT, Features.SNEAK, Features.WALK)) {
				feature.reset();
				feature.keys().forEach(key -> key.setKey(key.getDefaultKey()));
			}
			KeyMapping.resetMapping();
		});
	}

	private static ServerPlayer server(Minecraft game) {
		return game.getSingleplayerServer().getPlayerList().getPlayers().getFirst();
	}

	private void changesTheSky() {
		Stage.command(this.context, "time set noon");
		Stage.command(this.context, "weather clear 10000");
		this.context.waitTicks(5);
		this.context.runOnClient(game -> {
			Features.SKY_TIME.turn(true);
			FeaturesTest.<Option.Range>option(Features.SKY_TIME, "time_hour").set(0f);
			Features.SKY_WEATHER.turn(true);
			choose(Features.SKY_WEATHER, "weather", "THUNDER");
		});
		this.context.waitTicks(5);
		check(this.ask(game -> game.level.getOverworldClockTime() % 24000) == 18000, "it looks like midnight");
		check(Math.abs(this.ask(game -> server(game).level().getOverworldClockTime() % 24000) - 6000) < 100, "it is still noon on the server");
		check(Math.abs(this.ask(game -> Features.SKY_TIME.real(() -> game.level.getOverworldClockTime()) % 24000) - 6000) < 100, "the real time is still known");
		check(this.ask(game -> game.level.getRainLevel(1)) == 1 && this.ask(game -> game.level.getThunderLevel(1)) == 1, "there is a thunderstorm");
		check(!this.ask(game -> game.level.isRaining()), "but it doesn't really rain");
		check(this.ask(game -> server(game).level().getRainLevel(1)) < 0.5, "and not on the server");
		this.context.waitTicks(40);
		check(Math.abs(this.ask(game -> Features.SKY_TIME.real(() -> game.level.getOverworldClockTime()) % 24000) - 6000) < 150, "the real time goes on as before");
		this.context.runOnClient(game -> {
			Features.SKY_TIME.reset();
			Features.SKY_WEATHER.reset();
		});
		check(this.ask(game -> game.level.getRainLevel(1)) < 0.5, "the real weather is back");
	}

	private boolean makes(ParticleOptions particle) {
		return this.ask(game -> game.particleEngine.createParticle(particle, game.player.getX(), game.player.getY() + 1, game.player.getZ(), 0, 0, 0) != null);
	}

	private void leavesOutParticles() {
		check(this.makes(ParticleTypes.CRIT), "there are particles");
		this.context.runOnClient(game -> {
			Features.PARTICLES.turn(true);
			FeaturesTest.<Option.Switch>option(Features.PARTICLES, "particles_hits").set(false);
			Features.PARTICLES.changed();
		});
		check(!this.makes(ParticleTypes.CRIT), "hits have none any more");
		check(this.makes(ParticleTypes.HEART), "hearts still have some");
		this.context.runOnClient(game -> {
			FeaturesTest.<Option.Range>option(Features.PARTICLES, "particle_amount").set(0f);
			Features.PARTICLES.changed();
		});
		check(!this.makes(ParticleTypes.HEART), "with an amount of nothing there are none");
		this.context.runOnClient(game -> Features.PARTICLES.reset());
	}

	/** The game's own list of what is in a box, which our picture is instead of, also while it waits for the Shift key. */
	private void showsBoxes() {
		check(!this.listsContents(), "the picture is instead of the game's own list");
		this.context.runOnClient(game -> Features.BOX_PREVIEW.options().stream().filter(option -> option.key().equals("box_contents")).findFirst().orElseThrow()
				.read(new com.google.gson.JsonPrimitive("shift")));
		check(!this.listsContents(), "nor is there one if the picture needs the Shift key");
		this.context.runOnClient(game -> FeaturesTest.<Option.Switch>option(Features.BOX_PREVIEW, "box_list").set(true));
		check(this.listsContents(), "the list can be brought back");
		this.context.runOnClient(game -> {
			Features.BOX_PREVIEW.reset();
			Features.BOX_PREVIEW.turn(false);
		});
		check(this.listsContents(), "and without the feature everything is as the game has it");
		this.context.runOnClient(game -> Features.BOX_PREVIEW.reset());
	}

	private boolean listsContents() {
		return this.ask(game -> {
			ItemStack box = new ItemStack(Items.SHULKER_BOX);
			box.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(new ItemStack(Items.DIAMOND, 5))));
			return box.getTooltipLines(Item.TooltipContext.of(game.level), game.player, TooltipFlag.NORMAL).stream()
					.anyMatch(line -> line.getString().contains(new ItemStack(Items.DIAMOND).getHoverName().getString()));
		});
	}

	private void remembersPlaces() {
		check(this.ask(game -> Features.WAYPOINTS.here().size()) == 0, "a new world has no waypoints");
		this.context.getInput().pressKey(InputConstants.KEY_B);
		this.context.waitTicks(3);
		check(this.ask(game -> game.gui.screen() instanceof WaypointScreen), "the key asks for a name");
		this.context.getInput().typeChars("Home base");
		this.context.getInput().pressKey(InputConstants.KEY_RSHIFT);
		this.context.waitTick();
		this.steps.clickRow("Emoji");
		this.context.getInput().pressKey(InputConstants.KEY_RIGHT);
		this.context.getInput().pressKey(InputConstants.KEY_RIGHT);
		this.steps.clickRow("X");
		this.context.getInput().typeChars("a-");
		for (int i = 0; i < 9; i++) {
			this.context.getInput().pressKey(InputConstants.KEY_BACKSPACE);
		}
		this.context.getInput().typeChars("-12b3");
		this.context.getInput().pressKey(InputConstants.KEY_RETURN);
		this.context.waitTicks(2);
		check(this.ask(game -> game.gui.screen()) == null, "the Enter key adds it and goes back to the game");
		Waypoint named = this.ask(game -> Features.WAYPOINTS.here().getFirst());
		check(named.name.equals("Home base") && named.letters().equals("\uD83C\uDFE0"), "it has the name that was typed, and is " + named.name + " with " + named.letters());
		check(named.x == -123, "only numbers can be typed for a coordinate, and it is " + named.x);
		this.context.getInput().pressKey(InputConstants.KEY_B);
		this.context.waitTicks(3);
		this.context.getInput().typeChars("Nothing");
		this.context.getInput().pressKey(InputConstants.KEY_ESCAPE);
		this.context.waitTicks(2);
		check(this.ask(game -> Features.WAYPOINTS.here().size()) == 1, "the Escape key adds nothing");
		check(this.ask(game -> Features.WAYPOINTS.draft().color) != named.color, "the next one has another colour");
		named.symbol = "";
		check(named.letters().equals("HB"), "without an emoji, there are the first letters of the name");
		named.death = true;
		named.symbol = "X";
		check(named.letters().equals(Waypoint.SKULL), "the place of a death that is already saved gets a skull, too");
		this.context.runOnClient(game -> Features.WAYPOINTS.remove(named));

		Waypoint place = this.ask(game -> Features.WAYPOINTS.add());
		check(this.ask(game -> game.player.blockPosition().getX()) == place.x, "it is where the player is");
		this.context.getInput().pressKey(InputConstants.KEY_U);
		this.context.waitTicks(3);
		check(this.ask(game -> game.gui.screen() instanceof Hub) && this.steps.hasRow(place.name), "a key shows all of them");
		this.context.getInput().pressKey(InputConstants.KEY_ESCAPE);
		this.context.waitTicks(2);
		check(this.ask(game -> game.gui.screen()) == null, "and from there it goes back to the game");
		this.context.setScreen(() -> new Hub(null, Hub.Place.PLAYING));
		this.context.waitTicks(3);
		this.steps.clickRow("Waypoints", 12, InputConstants.MOUSE_BUTTON_LEFT);
		this.context.waitTicks(3);
		this.steps.clickRow(place.name);
		this.context.waitTicks(3);
		this.steps.clickRow("Name");
		this.context.getInput().typeChars("!x");
		this.context.getInput().pressKey(InputConstants.KEY_BACKSPACE);
		this.context.waitTick();
		this.context.getInput().pressKey(InputConstants.KEY_RSHIFT);
		this.context.waitTick();
		check(this.ask(game -> game.gui.screen() instanceof Hub), "the key for the menu doesn't close it while a name is typed");
		check(place.name.equals("Waypoint 1!"), "its name can be typed, and is " + place.name);
		this.context.setScreen(() -> null);
		this.context.runOnClient(game -> Hidden.set(Waypoints.class, Features.WAYPOINTS, "worlds", null));
		Waypoint read = this.ask(game -> Features.WAYPOINTS.here().getFirst());
		check(read != place && read.name.equals(place.name) && read.x == place.x && read.z == place.z && read.dimension.equals(place.dimension),
				"it is in the file, with its new name");
		this.context.setScreen(() -> new Hub(null, Hub.Place.PLAYING));
		this.context.waitTicks(3);
		this.steps.clickRow("Waypoints", 12, InputConstants.MOUSE_BUTTON_LEFT);
		this.context.waitTicks(3);
		this.steps.clickRow(read.name);
		this.context.waitTicks(3);
		this.steps.clickRow("Remove this waypoint");
		this.context.waitTicks(3);
		check(this.ask(game -> Features.WAYPOINTS.here().size()) == 0, "it is gone");
		this.context.setScreen(() -> null);

		Stage.command(this.context, "kill @a");
		this.context.waitTicks(10);
		check(this.ask(game -> Features.WAYPOINTS.here().stream().filter(one -> one.death).count()) == 1, "the place of the death is marked");
		this.context.runOnClient(game -> game.player.respawn());
		this.context.waitFor(game -> game.player.isAlive() && game.gui.screen() == null, 100);
		this.context.runOnClient(game -> List.copyOf(Features.WAYPOINTS.here()).forEach(Features.WAYPOINTS::remove));
	}

	private static boolean hasMark(Player player) {
		return (player.getEntityData().get(Player.DATA_PLAYER_MODE_CUSTOMISATION) & 0x80) != 0;
	}

	/** The mark goes to the server with the settings, and comes back with everything else about the player. */
	private void tellsWhoPlays() {
		check(hasMark(this.ask(FeaturesTest::server)), "the server has the mark");
		check(this.ask(game -> hasMark(game.player)), "the server passes the mark on");
		this.context.runOnClient(game -> {
			FeaturesTest.<Option.Switch>option(Features.NAME_TAGS, "name_tell").set(false);
			Features.NAME_TAGS.changed();
		});
		this.context.waitTicks(10);
		check(!hasMark(this.ask(FeaturesTest::server)), "the mark is only there if the player wants it");
		this.context.runOnClient(game -> Features.NAME_TAGS.reset());
		this.context.waitTicks(10);
		check(hasMark(this.ask(FeaturesTest::server)), "it can come back");
		String shown = this.ask(game -> Features.NAME_TAGS.above(game.player, Component.literal("Name")).getString());
		check(shown.equals("\uE000 Name"), "the flask is next to the name");
		String listed = this.ask(game -> game.gui.hud.getTabList().getNameForDisplay(game.getConnection().getPlayerInfo(game.player.getUUID())).getString());
		check(listed.startsWith("\uE000 "), "the flask is also in the list of players: " + listed);
		check(this.ask(game -> game.font.width(Features.NAME_TAGS.above(game.player, Component.empty())) > 6), "the font has a flask");
	}

	/** Switches everything on, with each value of each option, and lets the game draw it. */
	private void everyOptionWorks() {
		this.context.runOnClient(game -> Features.all().forEach(feature -> feature.turn(true)));
		int most = this.ask(game -> Features.all().stream().flatMap(feature -> feature.options().stream()).mapToInt(FeaturesTest::steps).max().orElse(0));
		for (CameraType view : CameraType.values()) {
			this.context.runOnClient(game -> game.options.setCameraType(view));
			for (int step = 0; step < most; step++) {
				int now = step;
				this.context.runOnClient(game -> Features.all().forEach(feature -> {
					feature.options().forEach(option -> set(option, now));
					feature.changed();
				}));
				this.context.waitTicks(2);
			}
		}
		this.context.runOnClient(game -> {
			game.options.setCameraType(CameraType.FIRST_PERSON);
			Features.all().forEach(Feature::reset);
		});
		this.context.waitTicks(3);
	}

	private static int steps(Option<?> option) {
		return option instanceof Option.Choice<?> choice ? choice.values().size() : 3;
	}

	private static void set(Option<?> option, int step) {
		switch (option) {
			case Option.Switch onOff -> onOff.set(step % 2 == 0);
			case Option.Range range -> range.set(step % 3 == 0 ? range.from() : step % 3 == 1 ? range.to() : (range.from() + range.to()) / 2);
			case Option.Choice<?> choice -> setChoice(choice, step);
			case Option.Color color -> color.reset();
		}
	}

	private static <E extends Enum<E>> void setChoice(Option.Choice<E> choice, int step) {
		choice.set(choice.values().get(step % choice.values().size()));
	}
}
