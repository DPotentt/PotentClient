package io.github.dpotentt.potentclient.gametest;

import static io.github.dpotentt.potentclient.gametest.Steps.check;

import io.github.dpotentt.potentclient.PotentClient;
import io.github.dpotentt.potentclient.terrain.RandomViews;
import java.util.List;
import java.util.Random;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/** What we draw of the world has to be the same as what the game would draw. It needs "lists+" in tools/play.py. */
public final class ListsTest extends GameTest {
	private static final int TURNS = 300, VIEWS = 4, DISTANCE = 10;
	private static final List<Block> BLOCKS = List.of(Blocks.STONE, Blocks.AIR, Blocks.WATER, Blocks.OAK_LEAVES, Blocks.ICE, Blocks.SHORT_GRASS);

	private final Random random = new Random(5);

	/** Without the lists, there is nothing to compare. */
	@Override
	protected boolean isSpecial() {
		return true;
	}

	@Override
	protected void run() {
		this.context.runOnClient(game -> game.options.renderDistance().set(DISTANCE));
		this.enterWorld();
		// From above, there is more to see.
		this.context.runOnClient(this::flyAndBuild);
		this.context.waitTicks(200);
		this.context.waitFor(game -> game.levelRenderer.hasRenderedAllSections(), 20 * 60);
		// The game makes sections all the time, sorts others again and forgets those that are far away, so everything moves around.
		for (int turn = 0; turn < TURNS; turn++) {
			this.context.runOnClient(this::flyAndBuild);
			this.context.waitTick();
			this.context.runOnClient(game -> RandomViews.check(game, this.random, VIEWS));
		}
		int parts = RandomViews.parts, buffers = RandomViews.batches;
		PotentClient.LOG.info("Lists: all {} parts in {} views are the same, and they came from up to {} buffers. {} of them were beside another picture",
				parts, TURNS * VIEWS, buffers, RandomViews.beside);
		check(parts > 100 * TURNS * VIEWS && buffers > 5, "there was enough to compare: " + parts + " from " + buffers);
		this.leaveWorld();
	}

	private void flyAndBuild(Minecraft game) {
		MinecraftServer server = game.getSingleplayerServer();
		int seed = this.random.nextInt();
		game.player.setYRot(this.random.nextFloat() * 360);
		game.player.setXRot(this.random.nextFloat() * 90 - 30);
		server.execute(() -> {
			Random random = new Random(seed);
			ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
			player.setGameMode(GameType.SPECTATOR);
			player.teleportTo(player.getX() + 0.7, 90, player.getZ() + 0.3);
			for (int i = 0; i < 20; i++) {
				BlockPos place = player.blockPosition().offset(random.nextInt(60) - 30, random.nextInt(40) - 35, random.nextInt(60) - 30);
				player.level().setBlockAndUpdate(place, BLOCKS.get(random.nextInt(BLOCKS.size())).defaultBlockState());
			}
		});
	}
}
