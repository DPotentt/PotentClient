package io.github.dpotentt.potentclient.link;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import io.github.dpotentt.potentclient.link.AccountLine.Address;
import io.github.dpotentt.potentclient.link.AccountLine.Player;
import io.github.dpotentt.potentclient.link.AccountLine.ProblemException;
import io.github.dpotentt.potentclient.link.AccountLine.Session;
import io.github.dpotentt.potentclient.link.FriendList.Friend;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/** Both sides are tested with the same questions and answers: the launcher's side in launcher/core/tests/services/account_line.rs. */
final class AccountLineTest {
	/** The one in the samples. */
	private static final String PASSWORD = "0f1e2d3c";
	private static final String SAM = "22222222222242228222222222222222";

	private static String sample(String name) throws IOException {
		try (var file = AccountLineTest.class.getResourceAsStream("/accounts/" + name + ".json")) {
			return new String(file.readAllBytes(), StandardCharsets.UTF_8);
		}
	}

	@FunctionalInterface
	private interface Question<T> {
		T ask(AccountLine line) throws Exception;
	}

	/** Asks something with a launcher that expects exactly one question, and gives one answer to it. */
	private static <T> T ask(String expected, String answer, Question<T> question) throws Exception {
		try (ServerSocket launcher = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
			CompletableFuture<String> asked = CompletableFuture.supplyAsync(() -> {
				try (Socket socket = launcher.accept()) {
					String line = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8)).readLine();
					try {
						socket.getOutputStream().write(answer.getBytes(StandardCharsets.UTF_8));
					} catch (SocketException e) {
						// The game may hang up in the middle of an answer that is much too long.
						assertTrue(answer.length() > 100_000, e.toString());
					}
					return line;
				} catch (IOException e) {
					throw new IllegalStateException(e);
				}
			});
			try {
				return question.ask(new AccountLine(new Address(launcher.getLocalPort(), PASSWORD)));
			} finally {
				assertEquals(JsonParser.parseString(sample(expected)), JsonParser.parseString(asked.get(5, TimeUnit.SECONDS)));
			}
		}
	}

	@Test
	void asksWhoIsSignedIn() throws Exception {
		List<Player> players = ask("ask-accounts", sample("accounts"), AccountLine::accounts);
		assertEquals(List.of(new Player("11111111111141118111111111111111", "AlexTester", false), new Player(SAM, "SamTester", false)), players);
	}

	@Test
	void switches() throws Exception {
		Session session = ask("ask-switch", sample("session"), line -> line.switchTo(SAM));
		assertEquals(new Session(SAM, "SamTester", "a token", "2533274790000002"), session);
	}

	@Test
	void letsThePlayerSignIn() throws Exception {
		ask("ask-sign-in", sample("sign-in"), line -> {
			line.signIn();
			return null;
		});
	}

	@Test
	void connectsDiscord() throws Exception {
		AccountLine.Discord answer = ask("ask-discord", sample("discord"), line -> line.discord("connect"));
		assertFalse(answer.connected());
		assertTrue(answer.open().startsWith("https://discord.com/oauth2/authorize?"));
	}

	@Test
	void hearsAboutFriends() throws Exception {
		FriendList list = ask("ask-friends", sample("friends"), line -> line.friends(Long.MAX_VALUE));
		assertEquals(FriendList.State.ONLINE, list.state());
		assertEquals(7, list.version());
		Friend sam = list.find(SAM);
		assertTrue(sam.is(FriendList.Relation.FRIEND));
		assertEquals(new FriendList.Presence(FriendList.Doing.PLAYING, "26.4.1"), sam.presence());
		assertEquals("hello", sam.last().text());
		assertEquals(1, sam.unread());
		assertNull(list.find("somebody"));
	}

	/** A newer launcher could know something that isn't in our lists. */
	@Test
	void friendsThatCantBeUnderstoodAreNone() {
		for (String wrong : List.of("\"playing\"", "\"friend\"", "\"online\"")) {
			assertThrows(IOException.class, () -> ask("ask-friends", sample("friends").replace(wrong, "\"something else\""),
					line -> line.friends(Long.MAX_VALUE)), wrong);
		}
	}

	@Test
	void chats() throws Exception {
		FriendList.Chat chat = ask("ask-chat", sample("chat"), line -> line.chat(SAM, false));
		assertEquals(List.of("hey Sam 😀", "hello"), chat.messages().stream().map(FriendList.Message::text).toList());
		assertTrue(chat.whole());
		assertDone("ask-send", line -> line.send(SAM, "hey Sam 😀"));
		assertDone("ask-friend-add", line -> line.friend("add", "name", "SamTester"));
		assertDone("ask-friend-read", line -> line.friend("read", "with", SAM));
		assertDone("ask-friend-hide", line -> line.hide(true));
	}

	@FunctionalInterface
	private interface Deed {
		void on(AccountLine line) throws Exception;
	}

	private static void assertDone(String question, Deed deed) throws Exception {
		ask(question, sample("done"), line -> {
			deed.on(line);
			return null;
		});
	}

	@Test
	void aProblemIsToldInTheLaunchersWords() {
		ProblemException problem = assertThrows(ProblemException.class, () -> ask("ask-switch", sample("problem"), line -> line.switchTo(SAM)));
		assertEquals("Microsoft asks you to sign in again.", problem.getMessage());
	}

	/** What a launcher sends that doesn't know the password or the question: nothing. */
	@Test
	void noAnswerIsLikeNoLauncher() {
		assertThrows(IOException.class, () -> ask("ask-accounts", "", AccountLine::accounts));
		assertThrows(IOException.class, () -> ask("ask-accounts", sample("sign-in"), AccountLine::accounts));
		assertThrows(IOException.class, () -> ask("ask-accounts", "x".repeat(200_000) + "\n", AccountLine::accounts));
	}

	@Test
	void aClosedLauncherIsNoticedAtOnce() throws IOException {
		int port;
		try (ServerSocket launcher = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
			port = launcher.getLocalPort();
		}
		assertThrows(IOException.class, () -> new AccountLine(new Address(port, PASSWORD)).accounts());
	}

	/** Logs and crash reports can end up on the internet. */
	@Test
	void secretsAreNeverPrinted() throws Exception {
		Session session = ask("ask-switch", sample("session"), line -> line.switchTo(SAM));
		assertFalse(session.toString().contains("a token"));
		assertFalse(new Address(1, PASSWORD).toString().contains(PASSWORD));
		IOException unreadable = assertThrows(IOException.class,
				() -> ask("ask-switch", "{\"session\": {\"access_token\": \"a token\", \"id\": []}}\n", line -> line.switchTo(SAM)));
		for (Throwable e = unreadable; e != null; e = e.getCause()) {
			assertFalse(String.valueOf(e.getMessage()).contains("a token"), e.toString());
		}
	}
}
