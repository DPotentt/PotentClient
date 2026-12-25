package io.github.dpotentt.potentclient.flight;

import com.mojang.blaze3d.systems.RenderSystem;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.client.InactivityFpsLimit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.debug.DebugScreenEntries;
import net.minecraft.client.gui.components.debug.DebugScreenEntryStatus;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.tutorial.TutorialSteps;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

/** The world that everything here happens in: the demo's, which is the same for everybody. */
final class World {
	private static final String NAME = "Demo_World";
	/** Frames wait for the screen. Only useful to find out whether that works. */
	private static final boolean VSYNC = System.getenv("POTENT_FLIGHT_VSYNC") != null;

	private World() {
	}

	/** What draws all of this. */
	static Map<String, Object> graphics() {
		var device = RenderSystem.getDevice()
				//? if >=26.2
				.getDeviceInfo()
				//? end
				;
		Map<String, Object> all = new LinkedHashMap<>();
		//? if >=26.2
		all.put("graphics", device.backendName());
		all.put("device", device.name());
		all.put("driver", device.driverInfo());
		//? else
		//- all.put("graphics", device.getBackendName());
		//- all.put("device", device.getRenderer());
		//- all.put("driver", device.getVersion());
		//? end
		return all;
	}

	/** Opens the world, or makes it. Usually, the frames come as fast as they can. */
	static void open(Minecraft game, int distance) {
		game.options.enableVsync().set(VSYNC);
		game.options.framerateLimit().set(260);
		game.options.inactivityFpsLimit().set(InactivityFpsLimit.MINIMIZED);
		game.options.pauseOnLostFocus = false;
		game.options.renderDistance().set(distance);
		game.options.simulationDistance().set(5);
		game.options.bobView().set(false);
		game.options.tutorialStep = TutorialSteps.NONE;
		game.getTutorial().setStep(TutorialSteps.NONE);
		// The game measures its graphics card only for this line of the debug screen.
		game.debugEntries.setStatus(DebugScreenEntries.GPU_UTILIZATION, DebugScreenEntryStatus.ALWAYS_ON);
		if (game.getLevelSource().levelExists(NAME)) {
			game.createWorldOpenFlows().openWorld(NAME, () -> {
				throw new IllegalStateException("The world can't be opened");
			});
		} else {
			game.createWorldOpenFlows().createFreshLevel(NAME, MinecraftServer.DEMO_SETTINGS, WorldOptions.DEMO_OPTIONS,
					WorldPresets::createNormalWorldDimensions, game.gui.screen());
		}
	}

	/** Runs commands with all permissions. */
	static void command(Minecraft game, String... commands) {
		MinecraftServer server = game.getSingleplayerServer();
		server.execute(() -> {
			for (String command : commands) {
				server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), command);
			}
		});
	}

	/** Puts the player exactly there. Without this, the game would smooth the way from one tick to the next. */
	static void put(LocalPlayer player, double x, double y, double z, float yaw, float pitch) {
		player.snapTo(x, y, z, yaw, pitch);
		player.setDeltaMovement(0, 0, 0);
		player.yHeadRot = player.yHeadRotO = yaw;
	}
}
