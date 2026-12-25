package io.github.dpotentt.potentclient.gametest;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Plays the launcher and Mojang's services for two people who don't exist. It can only be reached from this computer, and
 * it writes down what it is asked.
 */
final class PretendServices implements AutoCloseable {
	static final Person ALEX = new Person("11111111111141118111111111111111", "AlexTester", "a-token-for-alex", true);
	/** Their parents don't let them play on servers. */
	static final Person SAM = new Person("22222222222242228222222222222222", "SamTester", "a-token-for-sam", false);

	private static final String PASSWORD = "a-password-for-this-test";
	private static final InetAddress HERE = InetAddress.getLoopbackAddress();
	private static final String ENDPOINTS = """
			authentication getPublicKeys,loginXbox
			session getProfileById,verify,join
			player updatePresence,sendReport,getAttributes,getFriends,getCertificates,updateAttributes,updateFriends,getBlocklist
			profiles getManyByName,getByName
			telemetry sendEvents
			signaling getConfiguration,connect
			""";

	/** Until Minecraft 26.2, the game knew the services' own addresses. */
	private static final Map<String, String> OLD_NAMES = Map.of("player/attributes", "getAttributes", "friends", "getFriends");

	private final ServerSocket launcher = new ServerSocket(0, 50, HERE);
	private final HttpServer mojang = HttpServer.create(new InetSocketAddress(HERE, 0), 50);
	/** What the launcher was asked, like "switch 2222…". */
	final List<String> launcherWasAsked = new CopyOnWriteArrayList<>();
	/** What Mojang was asked and with which token, like "getFriends a-token-for-alex". */
	final List<String> mojangWasAsked = new CopyOnWriteArrayList<>();
	/** Who has to sign in again. */
	volatile Person signedOut;
	/** What the launcher answers instead of switching. */
	volatile String problem;
	/** The launcher only switches once this is open. */
	volatile CountDownLatch mayAnswer = new CountDownLatch(0);

	/** What the launcher says about friends. Without it, it is one that knows no friends server. */
	final PretendFriends friends = new PretendFriends();
	/** Whether the player has said yes on Discord's page. */
	volatile boolean onDiscord;
	volatile String discordPage = "https://discord.com/oauth2/authorize?client_id=1";

	record Person(String id, String name, String token, boolean servers) {
	}

	PretendServices() throws IOException {
		Thread.ofPlatform().daemon().name("pretend launcher").start(this::playLauncher);
		this.mojang.createContext("/", this::playMojang);
		this.mojang.setExecutor(Executors.newCachedThreadPool(Thread.ofPlatform().daemon().name("pretend Mojang").factory()));
		this.mojang.start();
	}

	/** For the launch file. */
	String address() {
		return "\"accounts\": {\"port\": " + this.launcher.getLocalPort() + ", \"password\": \"" + PASSWORD + "\"}";
	}

	/** Where the game finds out where Mojang's services are. */
	private String discovery() {
		return "http://" + HERE.getHostAddress() + ":" + this.mojang.getAddress().getPort() + "/discovery";
	}

	/** Lets the game ask here instead of Mojang. */
	void replaceMojang() {
		System.setProperty("minecraft.api.discovery.host", this.discovery());
		for (String service : List.of("session", "services", "profiles")) {
			System.setProperty("minecraft.api." + service + ".host", this.discovery().replace("/discovery", ""));
		}
	}

	void closeLauncher() throws IOException {
		this.launcher.close();
	}

	@Override
	public void close() throws IOException {
		this.closeLauncher();
		this.mojang.stop(0);
	}

	private void playLauncher() {
		while (!this.launcher.isClosed()) {
			try {
				Socket socket = this.launcher.accept();
				Thread.ofPlatform().daemon().name("pretend launcher").start(() -> this.answer(socket));
			} catch (IOException e) {
				return;
			}
		}
	}

	private void answer(Socket socket) {
		try (socket) {
			String line = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8)).readLine();
			JsonObject question = JsonParser.parseString(line).getAsJsonObject();
			if (question.get("password").getAsString().equals(PASSWORD)) {
				socket.getOutputStream().write((this.reply(question) + "\n").getBytes(StandardCharsets.UTF_8));
			}
		} catch (IOException e) {
			// The test looks at what the game makes of it.
		}
	}

	private String reply(JsonObject question) {
		String ask = question.get("ask").getAsString();
		if (ask.equals("accounts")) {
			return Stream.of(ALEX, SAM).map(person -> "{\"id\":\"" + person.id + "\",\"name\":\"" + person.name + "\",\"needs_sign_in\":"
					+ (person == this.signedOut) + "}").collect(Collectors.joining(",", "{\"accounts\":[", "]}"));
		}
		if (List.of("friends", "chat", "send", "friend").contains(ask)) {
			return this.friends.reply(ask, question);
		}
		if (ask.equals("discord")) {
			String what = question.get("do").getAsString();
			if (!what.equals("look")) {
				this.launcherWasAsked.add("discord " + what);
				this.onDiscord = false;
			}
			return "{\"discord\":{\"connected\":" + this.onDiscord + ",\"open\":" + (what.equals("connect") ? "\"" + this.discordPage + "\"" : "null") + "}}";
		}
		if (ask.equals("sign_in")) {
			this.launcherWasAsked.add(ask);
			return "{\"sign_in\":{}}";
		}
		String id = question.get("account").getAsString();
		this.launcherWasAsked.add(ask + " " + id);
		try {
			if (!this.mayAnswer.await(20, TimeUnit.SECONDS)) {
				return "{\"problem\":\"The test has forgotten this.\"}";
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
		if (this.problem != null) {
			return "{\"problem\":\"" + this.problem + "\"}";
		}
		Person person = id.equals(ALEX.id) ? ALEX : SAM;
		return "{\"session\":{\"id\":\"" + person.id + "\",\"name\":\"" + person.name + "\",\"access_token\":\"" + person.token
				+ "\",\"xuid\":\"2533274790000001\"}}";
	}

	private void playMojang(HttpExchange exchange) throws IOException {
		String asked = exchange.getRequestURI().getPath().substring(1);
		String path = OLD_NAMES.getOrDefault(asked, asked);
		String token = String.valueOf(exchange.getRequestHeaders().getFirst("Authorization")).replace("Bearer ", "");
		this.mojangWasAsked.add(path + " " + token);
		String answer = switch (path) {
			case "discovery" -> this.endpoints();
			case "getAttributes" -> attributes(token.equals(ALEX.token));
			case "getFriends" -> "{\"friends\":[],\"outgoingRequests\":[],\"incomingRequests\":[" + (token.equals(ALEX.token) ? ""
					: "{\"profileId\":\"" + ALEX.id + "\",\"name\":\"" + ALEX.name + "\"}") + "]}";
			default -> null;
		};
		exchange.getResponseHeaders().add("Content-Type", "application/json");
		byte[] bytes = answer == null ? new byte[0] : answer.getBytes(StandardCharsets.UTF_8);
		exchange.sendResponseHeaders(answer == null ? 404 : 200, answer == null ? -1 : bytes.length);
		exchange.getResponseBody().write(bytes);
		exchange.close();
	}

	private String endpoints() {
		String here = this.discovery().replace("discovery", "");
		String services = ENDPOINTS.lines().map(line -> {
			String[] parts = line.split(" ");
			return "\"" + parts[0] + "\":{\"endpoints\":" + Stream.of(parts[1].split(","))
					.map(name -> "\"" + name + "\":{\"uri\":\"" + here + name + "\"}").collect(Collectors.joining(",", "{", "}")) + "}";
		}).collect(Collectors.joining(","));
		return "{\"environment\":\"test\",\"product\":\"minecraft\",\"discovery\":{\"product\":\"minecraft\"," + services + "}}";
	}

	private static String attributes(boolean servers) {
		return """
				{"privileges": {"onlineChat": {"enabled": %1$s}, "multiplayerServer": {"enabled": %1$s},
				"multiplayerRealms": {"enabled": %1$s}, "telemetry": {"enabled": false}, "optionalTelemetry": {"enabled": false}},
				"profanityFilterPreferences": {"enabled": false}, "chatPreferences": {"textCommunication": "ENABLED"},
				"friendsPreferences": {"friends": "ENABLED", "acceptInvites": "ENABLED"}, "banStatus": {"bannedScopes": {}}}
				""".formatted(servers);
	}
}
