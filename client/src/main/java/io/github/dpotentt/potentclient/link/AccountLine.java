package io.github.dpotentt.potentclient.link;

import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Asks the launcher about accounts and friends while the game runs (launcher/core/src/account_line.rs). Every question is a
 * connection of its own to a port of this computer, with one line of JSON each way. All methods wait for the answer, so
 * they don't belong on the game's thread. They fail with an IOException if the launcher was closed.
 */
public final class AccountLine {
	private static final byte[] THIS_COMPUTER = {127, 0, 0, 1};
	private static final int CONNECTING = 1_000;
	private static final int ANSWERING = 5_000;
	/** The launcher asks Microsoft, Xbox and Minecraft one after the other if the last session is too old. */
	private static final int NEW_SESSION = 90_000;
	/** The launcher only answers after a while if nothing about the friends changes. */
	private static final int NEWS = 40_000;
	/** It asks the friends server first. */
	private static final int FRIENDS = 40_000;
	private static final int LONGEST_ANSWER = 64 * 1024;
	/** Two hundred friends with their last messages, or a long chat. */
	private static final int LONGEST_FRIENDS = 4 * 1024 * 1024;

	private final Address address;

	/** Where the launcher listens, and the password that proves that the game was started by it. */
	public record Address(int port, String password) {
		@Override
		public String toString() {
			return "port " + this.port;
		}
	}

	/** @param needsSignIn whether Microsoft wants the player to sign in again */
	public record Player(String id, String name, boolean needsSignIn) {
	}

	/** What the game needs to play with an account. */
	public record Session(String id, String name, String accessToken, @Nullable String xuid) {
		@Override
		public String toString() {
			return "a session";
		}
	}

	/** The launcher can't do it. The message says why, in words for the player. */
	public static final class ProblemException extends Exception {
		private static final long serialVersionUID = 1;

		ProblemException(String message) {
			super(message);
		}
	}

	/**
	 * Whether the player's account on Discord is connected.
	 *
	 * @param open the page where Discord asks the player, if they want to connect it
	 */
	public record Discord(boolean connected, @Nullable String open) {
	}

	private record Reply(@Nullable List<Player> accounts, @Nullable Session session, @Nullable JsonObject signIn, @Nullable String problem,
			@Nullable FriendList friends, FriendList.@Nullable Chat chat, @Nullable Discord discord, @Nullable JsonObject done) {
	}

	public AccountLine(Address address) {
		this.address = address;
	}

	/** Who is signed in to the launcher. */
	public List<Player> accounts() throws IOException, ProblemException {
		return List.copyOf(given(this.ask(question("accounts"), ANSWERING, LONGEST_ANSWER).accounts()));
	}

	/** Makes another account the one that plays, in the launcher as well. */
	public Session switchTo(String id) throws IOException, ProblemException {
		JsonObject question = question("switch");
		question.addProperty("account", id);
		return given(this.ask(question, NEW_SESSION, LONGEST_ANSWER).session());
	}

	/** Lets the launcher open the page where the player signs in to one more account. */
	public void signIn() throws IOException, ProblemException {
		given(this.ask(question("sign_in"), ANSWERING, LONGEST_ANSWER).signIn());
	}

	/**
	 * The friends, once they aren't as the game knows them. If nothing changes, the answer still comes after a while.
	 *
	 * @param seen number of the list that is known
	 */
	public FriendList friends(long seen) throws IOException, ProblemException {
		JsonObject question = question("friends");
		question.addProperty("seen", seen);
		FriendList friends = given(this.ask(question, NEWS, LONGEST_FRIENDS).friends());
		if (!friends.isComplete()) {
			throw new IOException("the launcher's list of friends is incomplete");
		}
		return friends;
	}

	/** The chat with a friend, as far as it is loaded. @param more whether older messages should be loaded as well */
	public FriendList.Chat chat(String with, boolean more) throws IOException, ProblemException {
		JsonObject question = question("chat");
		question.addProperty("with", with);
		question.addProperty("more", more);
		return given(this.ask(question, FRIENDS, LONGEST_FRIENDS).chat());
	}

	public void send(String to, String text) throws IOException, ProblemException {
		JsonObject question = question("send");
		question.addProperty("to", to);
		question.addProperty("text", text);
		given(this.ask(question, FRIENDS, LONGEST_ANSWER).done());
	}

	/** Does something else about friends, such as {@code add} with a {@code name}. */
	public void friend(String what, String key, String value) throws IOException, ProblemException {
		JsonObject question = question("friend");
		question.addProperty("do", what);
		question.addProperty(key, value);
		given(this.ask(question, FRIENDS, LONGEST_ANSWER).done());
	}

	/** @param hidden whether the player looks offline from now on */
	public void hide(boolean hidden) throws IOException, ProblemException {
		JsonObject question = question("friend");
		question.addProperty("do", "hide");
		question.addProperty("hidden", hidden);
		given(this.ask(question, FRIENDS, LONGEST_ANSWER).done());
	}

	/** @param what {@code look}, {@code connect} or {@code disconnect} */
	public Discord discord(String what) throws IOException, ProblemException {
		JsonObject question = question("discord");
		question.addProperty("do", what);
		// The launcher signs in to our server for it if it hasn't yet.
		return given(this.ask(question, NEW_SESSION, LONGEST_ANSWER).discord());
	}

	private static JsonObject question(String ask) {
		JsonObject question = new JsonObject();
		question.addProperty("ask", ask);
		return question;
	}

	private static <T> T given(@Nullable T part) throws IOException {
		if (part == null) {
			throw new IOException("the launcher answered something else");
		}
		return part;
	}

	private Reply ask(JsonObject question, int patience, int longest) throws IOException, ProblemException {
		question.addProperty("password", this.address.password());
		Reply reply;
		try (Socket socket = new Socket(Proxy.NO_PROXY)) {
			socket.connect(new InetSocketAddress(InetAddress.getByAddress(THIS_COMPUTER), this.address.port()), CONNECTING);
			socket.setSoTimeout(patience);
			socket.getOutputStream().write((question + "\n").getBytes(StandardCharsets.UTF_8));
			reply = LaunchFile.GSON.fromJson(readLine(socket.getInputStream(), longest), Reply.class);
		} catch (JsonParseException e) {
			// The message of the exception could have a part of the answer in it.
			throw new IOException("the launcher's answer can't be read");
		}
		if (reply == null) {
			throw new IOException("the launcher gave no answer");
		}
		if (reply.problem() != null) {
			throw new ProblemException(reply.problem());
		}
		return reply;
	}

	private static String readLine(InputStream from, int longest) throws IOException {
		ByteArrayOutputStream line = new ByteArrayOutputStream();
		byte[] part = new byte[4096];
		for (int length = from.read(part); length >= 0; length = from.read(part)) {
			line.write(part, 0, length);
			if (part[length - 1] == '\n') {
				break;
			}
			if (line.size() > longest) {
				throw new IOException("the launcher's answer is far too long");
			}
		}
		return line.toString(StandardCharsets.UTF_8);
	}
}
