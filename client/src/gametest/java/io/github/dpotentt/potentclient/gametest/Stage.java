package io.github.dpotentt.potentclient.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.server.IntegratedServer;

/** Sets things up in the world with the game's own commands. */
final class Stage {
	private Stage() {
	}

	/** @param command without the slash; it can do everything */
	static void command(ClientGameTestContext context, String command) {
		context.runOnClient(game -> {
			IntegratedServer server = game.getSingleplayerServer();
			server.executeIfPossible(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), command));
		});
		context.waitTicks(2);
	}
}
