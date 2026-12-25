package io.github.dpotentt.potentclient.ui.friends;

import io.github.dpotentt.potentclient.game.Friends;
import io.github.dpotentt.potentclient.link.FriendList.Doing;
import io.github.dpotentt.potentclient.link.FriendList.Friend;
import io.github.dpotentt.potentclient.link.FriendList.Presence;
import io.github.dpotentt.potentclient.link.FriendList.Relation;
import io.github.dpotentt.potentclient.ui.Texts;
import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.draw.Type;
import io.github.dpotentt.potentclient.ui.widget.HexButton;
import io.github.dpotentt.potentclient.ui.widget.Row;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.PlayerSkin;

/** Somebody in the list on the left: the head, the name, and what they do or have written. */
final class PersonRow extends Row {
	private static final int HEAD = 14;
	private static final int BEFORE_NAME = 6 + HEAD + 7;

	private final Supplier<PlayerSkin> skin;
	private final Consumer<String> action;
	private Friend person;
	private boolean chosen;

	PersonRow(Friend person, Consumer<String> action) {
		super(Component.literal(person.name()), 25);
		this.person = person;
		this.skin = Friends.skin(person.id());
		this.action = action;
	}

	void update(Friend person, boolean chosen) {
		this.person = person;
		this.chosen = chosen;
		this.setMessage(Component.literal(person.name()));
	}

	static Component doing(Presence presence) {
		return switch (presence.state()) {
			case OFFLINE -> Texts.of("friends.offline");
			case ONLINE -> Texts.of("friends.online");
			case PLAYING -> Texts.of("friends.playing", presence.version() == null ? "Minecraft" : presence.version());
		};
	}

	/** A dot at the lower right corner of a head. */
	static void drawPresence(Canvas canvas, Presence presence, float x, float y) {
		int color = presence.state() == Doing.PLAYING ? Palette.PURPLE : presence.state() == Doing.ONLINE ? Palette.WHITE : Palette.FAINT;
		canvas.box(x - 3.5f, y - 3.5f, 7, 7, 3.5f, Palette.CARD);
		canvas.box(x - 2.5f, y - 2.5f, 5, 5, 2.5f, color);
	}

	private boolean hasNews() {
		return this.person.is(Relation.FRIEND) && this.person.unread() > 0;
	}

	private Component line() {
		if (this.hasNews() && this.person.last() != null) {
			return Component.literal(Friends.oneLine(this.person.last().text()));
		}
		return this.person.is(Relation.FRIEND) ? doing(this.person.presence()) : CommonComponents.EMPTY;
	}

	/** The narrator also says what is below the name. */
	@Override
	protected Component explanation() {
		return null;
	}

	@Override
	protected net.minecraft.network.chat.MutableComponent createNarrationMessage() {
		return wrapDefaultNarrationMessage(CommonComponents.joinForNarration(this.getMessage(), this.line()));
	}

	@Override
	public boolean standsAlone() {
		return true;
	}

	@Override
	protected void press(InputWithModifiers input) {
		this.action.accept(this.person.id());
	}

	@Override
	protected void draw(Canvas canvas, float lit) {
		float middle = this.getY() + this.getHeight() / 2f;
		if (this.chosen) {
			canvas.card(this.getX() + 1, this.getY() + 1, this.getWidth() - 2, this.getHeight() - 2, 5, 0xFF2F1D55, 0x66A855F7);
		} else {
			this.drawLight(canvas, lit);
		}
		canvas.face(this.skin.get(), this.getX() + 6, middle - HEAD / 2f, HEAD);
		if (this.person.is(Relation.FRIEND)) {
			drawPresence(canvas, this.person.presence(), this.getX() + 6 + HEAD, middle + HEAD / 2f);
		}
		float end = this.drawValue(canvas, this.getRight() - 6, middle, lit) - 5;
		float x = this.getX() + BEFORE_NAME;
		Component line = this.line();
		boolean two = !line.getString().isEmpty();
		canvas.text(Type.STRONG, canvas.fit(Type.STRONG, this.getMessage(), end - x), x, two ? middle - 4.5f : middle, Palette.TEXT);
		if (two) {
			canvas.text(Type.SMALL, canvas.fit(Type.SMALL, line, end - x), x, middle + 5, this.hasNews() ? Palette.TEXT : Palette.MUTED);
		}
	}

	@Override
	protected float drawValue(Canvas canvas, float right, float middle, float lit) {
		return this.hasNews() ? HexButton.drawCount(canvas, this.person.unread(), right, middle) : right;
	}
}
