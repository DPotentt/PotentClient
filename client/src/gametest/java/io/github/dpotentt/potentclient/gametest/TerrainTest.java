package io.github.dpotentt.potentclient.gametest;

import io.github.dpotentt.potentclient.terrain.RandomBiomes;
import io.github.dpotentt.potentclient.terrain.RandomTerrain;
import net.minecraft.client.Minecraft;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;

/** The terrain that Rust makes has to be the same as the game's, whatever is in the world. It needs "rust+" in tools/play.py. */
public final class TerrainTest extends GameTest {
	private static final int SECONDS = Integer.getInteger("potent.terrain-test.seconds", 12);

	/** Otherwise there may be no library that could be tested. */
	@Override
	protected boolean isSpecial() {
		return System.getProperty("potent.improvements", "").isEmpty();
	}

	@Override
	protected void run() {
		this.enterWorld();
		this.context.runOnClient(game -> RandomTerrain.check(game, 1, SECONDS));
		// What blocks look like depends on where they are. Far away the numbers get big, and they are negative here.
		this.context.runOnClient(game -> {
			MinecraftServer server = game.getSingleplayerServer();
			server.execute(() -> {
				ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
				// Nobody should fall from there while the game is busy.
				player.setGameMode(GameType.SPECTATOR);
				player.teleportTo(-29_999_000, 200, -29_998_000);
			});
		});
		this.context.waitFor(TerrainTest::isAway, 20 * 60);
		this.context.runOnClient(game -> RandomTerrain.check(game, 2, SECONDS));
		this.context.runOnClient(game -> RandomTerrain.fail(game, 3));
		this.context.runOnClient(game -> RandomBiomes.check(game, 4));
		//? if <=1.21.11
		//- for (int options = 1; options < 4; options++) {
		//- 	boolean soft = (options & 1) == 0, cutout = (options & 2) == 0;
		//- 	this.context.runOnClient(game -> {
		//- 		game.options.ambientOcclusion().set(soft);
		//- 		game.options.cutoutLeaves().set(cutout);
		//- 		game.levelRenderer.allChanged();
		//- 	});
		//- 	// What was begun with other settings has to be done, or it gets mixed up.
		//- 	this.context.waitTicks(100);
		//- 	int seed = 4 + options;
		//- 	this.context.runOnClient(game -> RandomTerrain.check(game, seed, SECONDS / 2));
		//- }
		//? end
		this.leaveWorld();
	}

	/** Whether the player and the chunks around them have arrived. The level itself always says that it has a chunk. */
	private static boolean isAway(Minecraft game) {
		ChunkPos place = game.player.chunkPosition();
		return game.player.getX() < -29_000_000
				&& ChunkPos.rangeClosed(place, 3).allMatch(chunk -> game.level.getChunkSource().hasChunk(chunk.x(), chunk.z()));
	}
}
