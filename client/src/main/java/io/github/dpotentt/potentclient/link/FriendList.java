package io.github.dpotentt.potentclient.link;

import com.google.gson.annotations.SerializedName;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * What the launcher knows about the player's friends (launcher/core/src/friends.rs). It has the connection to the friends
 * server, so all of this only goes through the launcher, and nothing of it to the server that is played on.
 *
 * @param reason  why there is no connection, for the player
 * @param me      id of the account whose friends these are
 * @param hidden  whether the player looks offline to them
 * @param version another one after every change
 */
public record FriendList(State state, @Nullable String reason, @Nullable String me, boolean hidden, List<Friend> people, long version) {
	public enum State {
		/** This launcher knows no friends server. */
		@SerializedName("unavailable")
		UNAVAILABLE,
		@SerializedName("off")
		OFF,
		@SerializedName("no_account")
		NO_ACCOUNT,
		@SerializedName("connecting")
		CONNECTING,
		@SerializedName("online")
		ONLINE,
		@SerializedName("offline")
		OFFLINE
	}

	public enum Relation {
		@SerializedName("friend")
		FRIEND,
		/** The player has asked them. */
		@SerializedName("asked")
		ASKED,
		/** They have asked the player. */
		@SerializedName("asking")
		ASKING,
		@SerializedName("blocked")
		BLOCKED
	}

	public enum Doing {
		@SerializedName("offline")
		OFFLINE,
		@SerializedName("online")
		ONLINE,
		@SerializedName("playing")
		PLAYING
	}

	/** @param version of Minecraft, if they are playing */
	public record Presence(Doing state, @Nullable String version) {
	}

	/** @param at in milliseconds since 1970 */
	public record Message(long id, String from, String to, String text, long at) {
	}

	/** @param last the newest message of the chat with them */
	public record Friend(String id, String name, Relation relation, Presence presence, @Nullable Message last, int unread) {
		public boolean is(Relation relation) {
			return this.relation == relation;
		}
	}

	/** @param whole whether there are no older messages */
	public record Chat(List<Message> messages, boolean whole) {
	}

	/** Whether everything is there that the interface relies on. */
	boolean isComplete() {
		return this.state != null && this.people != null && this.people.stream().allMatch(person -> person != null && person.id != null
				&& person.name != null && person.relation != null && person.presence != null && person.presence.state != null);
	}

	public @Nullable Friend find(@Nullable String id) {
		for (Friend person : this.people) {
			if (person.id.equals(id)) {
				return person;
			}
		}
		return null;
	}
}
