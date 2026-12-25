package io.github.dpotentt.potentclient.game;

import com.mojang.authlib.exceptions.AuthenticationException;
import com.mojang.authlib.minecraft.UserApiService;
import com.mojang.authlib.minecraft.UserApiService.UserProperties;
//? if >=26.2
import com.mojang.authlib.services.FriendsService;
//? end
import com.mojang.authlib.services.MinecraftServicesDiscoveryService;
import com.mojang.authlib.services.ProfileResult;
//? if >=26.4
import com.mojang.authlib.services.signaling.MinecraftServicesSignalingService;
//? end
import com.mojang.realmsclient.RealmsAvailability;
import com.mojang.realmsclient.client.RealmsClient;
import com.mojang.realmsclient.gui.RealmsDataFetcher;
import com.mojang.realmsclient.gui.screens.RealmsNotificationsScreen;
import com.mojang.realmsclient.util.UploadTokenCache;
import com.mojang.util.UndashedUuid;
import io.github.dpotentt.potentclient.PotentClient;
import io.github.dpotentt.potentclient.link.AccountLine;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
//? if >=26.4
import net.minecraft.SharedConstants;
//? end
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.minecraft.client.gui.screens.social.PlayerSocialManager;
//? if >=26.2
import net.minecraft.client.gui.screens.social.RemoteFriendListUpdateHandler;
//? end
import net.minecraft.client.multiplayer.ProfileKeyPairManager;
import net.minecraft.client.multiplayer.chat.report.ReportEnvironment;
import net.minecraft.client.multiplayer.chat.report.ReportingContext;
import net.minecraft.client.telemetry.ClientTelemetryManager;
import net.minecraft.util.Util;
import org.jspecify.annotations.Nullable;

/**
 * An account that the running game can go on with. The game sets up everything that belongs to the account when it starts,
 * in the constructor of {@link Minecraft}. This does the same again for another one, in the same order.
 */
final class GameAccount {
	/** The game doesn't keep its own one. */
	private static @Nullable MinecraftServicesDiscoveryService services;

	private final AccountLine.Session session;
	private final UUID id;
	private final UserApiService api;
	private final UserProperties properties;
	private final @Nullable ProfileResult profile;
	//? if >=26.2
	private final FriendsService friends;
	//? end
	//? if >=26.4
	private final MinecraftServicesSignalingService signaling;
	//? end

	private GameAccount(AccountLine.Session session, UUID id, UserProperties properties, UserApiService api,
			@Nullable ProfileResult profile, MinecraftServicesDiscoveryService services) {
		this.session = session;
		this.id = id;
		this.api = api;
		this.properties = properties;
		this.profile = profile;
		//? if >=26.2
		this.friends = services.createFriendsService(session.accessToken());
		//? end
		//? if >=26.4
		this.signaling = services.createSignalingService(session.accessToken());
		//? end
	}

	/** Asks Mojang what the game wants to know about an account. That takes a moment, so not on the game's thread. */
	static GameAccount prepare(Minecraft game, AccountLine.Session session) {
		UUID id = UndashedUuid.fromStringLenient(session.id());
		MinecraftServicesDiscoveryService services = services(game);
		UserApiService api = services.createUserApiService(session.accessToken());
		UserProperties properties;
		try {
			properties = api.fetchProperties();
		} catch (AuthenticationException e) {
			// The game starts like this as well then. Servers and Realms say it if the account isn't allowed to play there.
			PotentClient.LOG.warn("Mojang doesn't say what the account may do: {}", e.toString());
			properties = UserApiService.OFFLINE_PROPERTIES;
		}
		ProfileResult profile = game.services().sessionService().fetchProfile(id, true);
		return new GameAccount(session, id, properties, api, profile, services);
	}

	private static synchronized MinecraftServicesDiscoveryService services(Minecraft game) {
		if (services == null) {
			//? if >=26.4
			services = MinecraftServicesDiscoveryService.create(game.getProxy(), true, SharedConstants.getCurrentVersion().id());
			//? elif <=26.2
			//- services = new MinecraftServicesDiscoveryService(game.getProxy());
			//? else
			//- services = MinecraftServicesDiscoveryService.create(game.getProxy(), true);
			//? end
		}
		return services;
	}

	/** On the game's thread, and only while no world is open and no server is connected. */
	void play(Minecraft game) {
		leave(game);

		// Many parts of the game hold on to this object, so it stays the same and has something else in it.
		User user = game.getUser();
		user.name = this.session.name();
		user.uuid = this.id;
		user.accessToken = this.session.accessToken();
		user.xuid = Optional.ofNullable(this.session.xuid());

		game.profileFuture = CompletableFuture.completedFuture(this.profile);
		game.userApiService = this.api;
		game.userPropertiesFuture = CompletableFuture.completedFuture(this.properties);

		//? if >=26.2
		RemoteFriendListUpdateHandler updates = new RemoteFriendListUpdateHandler(this.friends, game);
		game.remoteFriendListUpdateHandler = updates;
		game.playerSocialManager = new PlayerSocialManager(game, this.api, this.friends, updates);
		if (game.playerSocialManager.isFriendListEnabled()) {
			updates.start();
		}
		//? else
		//- game.playerSocialManager = new PlayerSocialManager(game, this.api);
		//? end

		RealmsClient.realmsClientInstance = null;
		RealmsAvailability.future = null;
		RealmsNotificationsScreen.trialAvailable = false;
		RealmsNotificationsScreen.hasUnreadNews = false;
		RealmsNotificationsScreen.hasUnseenNotifications = false;
		UploadTokenCache.TOKEN_CACHE.clear();
		game.realmsDataFetcher = new RealmsDataFetcher(RealmsClient.getOrCreate(game));

		game.telemetryManager = new ClientTelemetryManager(game, this.api, user);
		game.profileKeyPairManager = ProfileKeyPairManager.create(this.api, user, game.gameDirectory.toPath());
		game.reportingContext = ReportingContext.create(ReportEnvironment.local(), this.api);

		//? if >=26.4
		game.signalingClient = this.signaling;
		this.signaling.addPresenceListener(game.playerSocialManager.getPresenceHandler()::updatePresenceWith);
		this.signaling.addFriendsListener(update -> updates.applyFriendUpdate(update.updateType(), update.friendDto()));
		this.signaling.start();
		//? end
		PotentClient.LOG.info("The game goes on with another account");
	}

	/** Like the end of the game. Some of it waits for connections to close, and the picture shouldn't. */
	private static void leave(Minecraft game) {
		//? if >=26.3
		game.getPlayerSocialManager().getPresenceHandler().sendOfflinePresence();
		//? end
		//? if >=26.4
		MinecraftServicesSignalingService signaling = game.signalingClient;
		//? end
		//? if >=26.2
		RemoteFriendListUpdateHandler updates = game.remoteFriendListUpdateHandler;
		//? end
		ClientTelemetryManager telemetry = game.telemetryManager;
		Util.nonCriticalIoPool().execute(() -> {
			//? if >=26.4
			if (signaling != null) {
				signaling.close();
			}
			//? end
			//? if >=26.2
			updates.close();
			//? end
			telemetry.close();
		});
	}
}
