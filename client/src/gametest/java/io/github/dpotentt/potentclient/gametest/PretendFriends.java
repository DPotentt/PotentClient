package io.github.dpotentt.potentclient.gametest;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/** The part of a pretend launcher that has the friends of somebody who doesn't exist. */
final class PretendFriends {
	static final String ME = "44444444444444448444444444444444";
	private static final long YESTERDAY = System.currentTimeMillis() - 24 * 60 * 60 * 1000;

	/** What was asked about friends, like "add SamTester", without the questions for the list and for chats. */
	final List<String> asked = new CopyOnWriteArrayList<>();
	private final Map<String, Map<String, Object>> people = new LinkedHashMap<>();
	private final Map<String, List<Map<String, Object>>> chats = new LinkedHashMap<>();
	private String state = "unavailable";
	private String reason;
	private boolean hidden;
	private long version;
	private long messages;
	/** What is answered instead of doing something. */
	private String problem;

	synchronized void state(String state, String reason) {
		this.state = state;
		this.reason = reason;
		this.changed();
	}

	synchronized void problem(String problem) {
		this.problem = problem;
	}

	/** @param playing a version of Minecraft, "" if they are only online, or null */
	synchronized void person(String id, String name, String relation, String playing) {
		Map<String, Object> person = this.people.computeIfAbsent(id, key -> new LinkedHashMap<>(Map.of("id", id, "unread", 0)));
		person.put("name", name);
		person.put("relation", relation);
		person.put("presence", playing == null ? Map.of("state", "offline") : playing.isEmpty() ? Map.of("state", "online")
				: Map.of("state", "playing", "version", playing));
		this.changed();
	}

	/** @param old whether it was written yesterday and has been read */
	synchronized void message(String with, boolean mine, String text, boolean old) {
		long id = ++this.messages;
		Map<String, Object> message = Map.of("id", id, "from", mine ? ME : with, "to", mine ? with : ME, "text", text,
				"at", old ? YESTERDAY + id * 40_000 : System.currentTimeMillis());
		this.chats.computeIfAbsent(with, key -> new ArrayList<>()).add(message);
		Map<String, Object> person = this.people.get(with);
		person.put("last", message);
		if (!mine && !old) {
			person.put("unread", (int) person.get("unread") + 1);
		}
		this.changed();
	}

	private void changed() {
		this.version++;
		this.notifyAll();
	}

	synchronized String reply(String ask, JsonObject question) {
		Gson gson = new Gson();
		if (ask.equals("friends")) {
			long until = System.currentTimeMillis() + 5_000;
			while (question.get("seen").getAsLong() == this.version && System.currentTimeMillis() < until) {
				try {
					this.wait(500);
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
					break;
				}
			}
			Map<String, Object> list = new LinkedHashMap<>(Map.of("state", this.state, "me", ME, "hidden", this.hidden, "version", this.version,
					"people", List.copyOf(this.people.values())));
			list.put("reason", this.reason);
			return gson.toJson(Map.of("friends", list));
		}
		if (ask.equals("chat")) {
			List<Map<String, Object>> all = this.chats.getOrDefault(question.get("with").getAsString(), List.of());
			boolean whole = question.get("more").getAsBoolean() || all.size() <= 20;
			return gson.toJson(Map.of("chat", Map.of("messages", whole ? List.copyOf(all) : List.copyOf(all.subList(all.size() - 20, all.size())), "whole", whole)));
		}
		if (ask.equals("send")) {
			this.asked.add("send " + question.get("text").getAsString());
		} else {
			String what = question.get("do").getAsString();
			String about = question.entrySet().stream().filter(part -> !List.of("ask", "do", "password").contains(part.getKey()))
					.map(part -> part.getValue().getAsString()).findFirst().orElseThrow();
			this.asked.add(what + " " + about);
		}
		if (this.problem != null) {
			return gson.toJson(Map.of("problem", this.problem));
		}
		this.act(ask, question);
		return "{\"done\":{}}";
	}

	private void act(String ask, JsonObject question) {
		if (ask.equals("send")) {
			this.message(question.get("to").getAsString(), true, question.get("text").getAsString(), false);
			return;
		}
		switch (question.get("do").getAsString()) {
			case "accept" -> this.people.get(question.get("id").getAsString()).put("relation", "friend");
			case "remove", "unblock" -> this.people.remove(question.get("id").getAsString());
			case "block", "report" -> this.people.get(question.get("id").getAsString()).put("relation", "blocked");
			case "read" -> this.people.get(question.get("with").getAsString()).put("unread", 0);
			case "hide" -> this.hidden = question.get("hidden").getAsBoolean();
			default -> { }
		}
		this.changed();
	}
}
