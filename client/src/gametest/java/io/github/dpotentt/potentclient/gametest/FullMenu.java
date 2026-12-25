package io.github.dpotentt.potentclient.gametest;

import com.mojang.realmsclient.gui.screens.RealmsNotificationsScreen;
import io.github.dpotentt.potentclient.ui.menu.MainMenu;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
//? if >=26.2
import net.minecraft.client.gui.components.FriendsButton;
//? end
import net.minecraft.client.gui.screens.TitleScreen;

/**
 * The main menu of the full game, which has other lines than the one of the demo. The tests can't play the full game,
 * because that needs an account. So the game only says that it isn't the demo for the moment in which the title screen
 * makes its buttons. Nothing is started with them.
 */
final class FullMenu {
	private FullMenu() {
	}

	/** Until the size of the window changes, because then the title screen makes its buttons again. */
	static void open(ClientGameTestContext context) {
		context.runOnClient(game -> {
			Hidden.set(Minecraft.class, game, "demo", false);
			try {
				game.gui.setScreen(new MainMenu());
			} finally {
				Hidden.set(Minecraft.class, game, "demo", true);
			}
		});
	}

	/** As if friends had written and there was something new in Realms. Nobody is asked for that. */
	static void addNews(ClientGameTestContext context) {
		context.runOnClient(game -> {
			TitleScreen screen = (TitleScreen) game.gui.screen();
			//? if >=26.2
			FriendsButton friends = (FriendsButton) Hidden.get(TitleScreen.class, screen, "friends");
			friends.active = true;
			Hidden.set(FriendsButton.class, friends, "incomingRequestCount", 3);
			//? end
			Class<?> kind = RealmsNotificationsScreen.class;
			Object realms = Hidden.get(TitleScreen.class, screen, "realmsNotificationsScreen");
			Hidden.set(kind, realms, "validClient", CompletableFuture.completedFuture(true));
			Hidden.set(kind, realms, "currentConfiguration", Hidden.get(kind, realms, "showAll"));
			Hidden.set(kind, realms, "numberOfPendingInvites", 1);
			for (String news : new String[] {"trialAvailable", "hasUnreadNews", "hasUnseenNotifications"}) {
				Hidden.set(kind, null, news, true);
			}
		});
	}

	static void removeNews(ClientGameTestContext context) {
		context.runOnClient(game -> {
			for (String news : new String[] {"trialAvailable", "hasUnreadNews", "hasUnseenNotifications"}) {
				Hidden.set(RealmsNotificationsScreen.class, null, news, false);
			}
		});
	}
}
