package io.github.dpotentt.potentclient.ui.friends;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.dpotentt.potentclient.OwnKeys;
import io.github.dpotentt.potentclient.game.Friends;
import io.github.dpotentt.potentclient.link.FriendList;
import io.github.dpotentt.potentclient.link.FriendList.Chat;
import io.github.dpotentt.potentclient.link.FriendList.Friend;
import io.github.dpotentt.potentclient.link.FriendList.Message;
import io.github.dpotentt.potentclient.link.FriendList.Relation;
import io.github.dpotentt.potentclient.ui.OwnScreens;
import io.github.dpotentt.potentclient.ui.Texts;
import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Entrance;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.draw.Paint;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.draw.Type;
import io.github.dpotentt.potentclient.ui.menu.Backdrop;
import io.github.dpotentt.potentclient.ui.widget.ActionRow;
import io.github.dpotentt.potentclient.ui.widget.Heading;
import io.github.dpotentt.potentclient.ui.widget.HexButton;
import io.github.dpotentt.potentclient.ui.widget.Row;
import io.github.dpotentt.potentclient.ui.widget.ScrollList;
import io.github.dpotentt.potentclient.ui.widget.TextButton;
import io.github.dpotentt.potentclient.ui.widget.TextField;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.jspecify.annotations.Nullable;

/** Friends on the left, and the chat with one of them on the right. */
public final class FriendsScreen extends Screen {
	private static final int WIDEST = 540;
	private static final int HIGHEST = 330;
	/** The bar with the name of the window. */
	private static final int HEAD = 32;
	private static final int EDGE = 8;
	/** The line above a chat, with the friend's name. */
	private static final int NAME = 28;
	/** As the server has it. */
	private static final int LONGEST_MESSAGE = 500;
	private static final int LONGEST_NAME = 25;
	/** Milliseconds within which messages of the same person belong together. */
	private static final long TOGETHER = 5 * 60 * 1000;
	/** Ticks for which a message at the bottom is shown. */
	private static final int NOTE_SHOWN = 120;

	/** Asked before something that can't be undone. */
	private enum Question {
		REMOVE("friends.remove.question", "friends.remove.yes"),
		BLOCK("friends.block.question", "friends.block"),
		REPORT("friends.report.question", "friends.report.yes");

		private final String words;
		private final String yes;

		Question(String words, String yes) {
			this.words = words;
			this.yes = yes;
		}
	}

	/** What the right side shows. Other buttons are needed when it changes. */
	private record Pane(boolean isThere, @Nullable String id, @Nullable Relation relation, @Nullable Question question) {
	}

	private final @Nullable Screen parent;
	private final Friends friends = Friends.get();
	private final Backdrop backdrop = new Backdrop();
	private final Entrance entrance = new Entrance();
	private final Map<String, PersonRow> rows = new HashMap<>();
	private final ScrollList people = new ScrollList(Texts.of("friends"), false);
	private final ScrollList messages = new ScrollList(Texts.of("friends.chat"), false);
	private final HexButton done = new HexButton(0, 0, Icon.CLOSE, CommonComponents.GUI_DONE, input -> this.onClose());
	private final HexButton hide = new HexButton(0, 0, Icon.EYE_OFF, Texts.of("friends.hide"), input -> this.toggleHidden());
	private final HexButton ask = new HexButton(0, 0, Icon.PLUS, Texts.of("friends.add.send"), input -> this.add());
	private final HexButton send = new HexButton(0, 0, Icon.SEND, Texts.of("friends.send"), input -> this.send());
	private final HexButton remove = new HexButton(0, 0, Icon.TRASH, Texts.of("friends.remove"), input -> this.question(Question.REMOVE));
	private final HexButton block = new HexButton(0, 0, Icon.BAN, Texts.of("friends.block"), input -> this.question(Question.BLOCK));
	private final HexButton report = new HexButton(0, 0, Icon.FLAG, Texts.of("friends.report"), input -> this.question(Question.REPORT));
	private TextField name;
	private TextField text;
	private ScreenRectangle window = ScreenRectangle.empty();
	private Pane pane = new Pane(false, null, null, null);
	private @Nullable Question question;
	private @Nullable Friend partner;
	private @Nullable Chat shownChat;
	private int seen = -1;
	private int left;
	private int right;
	private int noteFor;
	private boolean sending;
	/** The game gives the keyboard to what was clicked, so the text field only gets it after that. */
	private boolean wantsToWrite;

	/** @param parent the screen to go back to, or nothing for the game */
	public FriendsScreen(@Nullable Screen parent) {
		super(Texts.of("friends"));
		this.parent = parent;
		// Whoever has written last is probably why the player is here.
		this.friends.people().stream().filter(person -> person.is(Relation.FRIEND) && person.unread() > 0 && person.last() != null)
				.max(Comparator.comparingLong(person -> person.last().id())).ifPresent(person -> this.friends.open(person.id()));
	}

	@Override
	public void added() {
		super.added();
		OwnScreens.waitForMouse();
		this.entrance.restart();
	}

	@Override
	public void init() {
		int margin = Math.clamp(Math.min(this.width, this.height) / 24, 4, 40);
		int width = Math.min(this.width - 2 * margin, WIDEST);
		int height = Math.min(this.height - 2 * margin, HIGHEST);
		this.window = new ScreenRectangle((this.width - width) / 2, (this.height - height) / 2, width, height);
		this.left = this.window.left() + EDGE;
		this.right = this.left + Math.clamp(width / 3, 90, 170) + 2 * EDGE;
		int top = this.window.top() + HEAD + EDGE;
		int bottom = this.window.bottom() - EDGE;
		int middle = this.window.top() + (HEAD - HexButton.SIZE) / 2;
		this.done.setPosition(this.window.right() - EDGE - HexButton.SIZE, middle);
		this.hide.setPosition(this.done.getX() - HexButton.SIZE - 4, middle);

		this.name = field(Texts.of("friends.add"), Icon.PLUS, LONGEST_NAME, this.name);
		this.text = field(Texts.of("friends.write.short"), Icon.CHAT, LONGEST_MESSAGE, this.text);
		this.partner = this.find();
		this.pane = this.wanted();
		if (this.pane.isThere()) {
			int end = this.right - 2 * EDGE;
			this.name.place(this.left, top, end - this.left - HexButton.SIZE - 3);
			this.ask.setPosition(end - HexButton.SIZE, top - (HexButton.SIZE - TextField.HEIGHT) / 2);
			int listTop = top + TextField.HEIGHT + 4;
			this.people.place(this.left - 2, listTop, end - this.left + 2 + ScrollList.BAR_ROOM, bottom - listTop + 4);
			this.addRenderableWidget(this.name);
			this.addRenderableWidget(this.ask);
			this.addRenderableWidget(this.people);
			this.placePane(top, bottom);
			this.addRenderableWidget(this.hide);
		}
		this.addRenderableWidget(this.done);
		this.seen = -1;
		this.shownChat = null;
		this.update();
	}

	private static TextField field(Component name, Icon icon, int longest, @Nullable TextField before) {
		TextField field = new TextField(name, icon, longest, text -> { });
		if (before != null) {
			field.setValue(before.getValue());
		}
		return field;
	}

	/** Also called whenever the window has another size. */
	@Override
	protected void setInitialFocus() {
		if (this.isChat()) {
			this.setInitialFocus(this.text);
		}
	}

	private Pane wanted() {
		return new Pane(this.friends.missing() == null, this.partner == null ? null : this.partner.id(),
				this.partner == null ? null : this.partner.relation(), this.question);
	}

	private @Nullable Friend find() {
		FriendList list = this.friends.list();
		return list == null ? null : list.find(this.friends.open());
	}

	private boolean isChat() {
		return this.partner != null && this.partner.is(Relation.FRIEND) && this.question == null;
	}

	private void placePane(int top, int bottom) {
		int end = this.window.right() - EDGE;
		if (this.isChat()) {
			this.report.setPosition(end - HexButton.SIZE, top - 2);
			this.block.setPosition(this.report.getX() - HexButton.SIZE - 3, top - 2);
			this.remove.setPosition(this.block.getX() - HexButton.SIZE - 3, top - 2);
			int textTop = bottom - TextField.HEIGHT;
			this.messages.place(this.right, top + NAME, end - this.right + 4, textTop - 5 - top - NAME);
			this.text.setHint(Texts.of("friends.write", this.partner.name()).withColor(Palette.FAINT));
			this.text.place(this.right, textTop, end - this.right - HexButton.SIZE - 3);
			this.send.setPosition(end - HexButton.SIZE, textTop - (HexButton.SIZE - TextField.HEIGHT) / 2);
			this.addRenderableWidget(this.messages);
			this.addRenderableWidget(this.text);
			this.addRenderableWidget(this.send);
			this.addRenderableWidget(this.remove);
			this.addRenderableWidget(this.block);
			this.addRenderableWidget(this.report);
			return;
		}
		List<TextButton> answers = this.partner == null ? List.of() : this.answers(this.partner);
		int gap = 5;
		int width = answers.stream().mapToInt(answer -> TextButton.widthOf(answer.getMessage())).sum() + gap * Math.max(0, answers.size() - 1);
		int x = (this.right + end - width) / 2;
		for (TextButton answer : answers) {
			answer.place(x, (top + bottom) / 2 + 30, TextButton.widthOf(answer.getMessage()), TextButton.HEIGHT);
			x = answer.getRight() + gap;
			this.addRenderableWidget(answer);
		}
	}

	private List<TextButton> answers(Friend person) {
		String id = person.id();
		if (this.question != null) {
			Question asked = this.question;
			return List.of(new TextButton(Texts.of(asked.yes), true, input -> {
				this.question = null;
				switch (asked) {
					case REMOVE -> this.friends.remove(id);
					case BLOCK -> this.friends.block(id);
					case REPORT -> this.friends.report(id);
				}
			}), new TextButton(CommonComponents.GUI_CANCEL, false, input -> this.question(null)));
		}
		return switch (person.relation()) {
			case FRIEND -> List.of();
			case ASKING -> List.of(new TextButton(Texts.of("friends.accept"), true, input -> this.friends.accept(id)),
					new TextButton(Texts.of("friends.decline"), false, input -> this.friends.remove(id)),
					new TextButton(Texts.of("friends.block"), false, input -> this.question(Question.BLOCK)));
			case ASKED -> List.of(new TextButton(Texts.of("friends.take_back"), false, input -> this.friends.remove(id)));
			case BLOCKED -> List.of(new TextButton(Texts.of("friends.unblock"), false, input -> this.friends.unblock(id)));
		};
	}

	private void question(@Nullable Question question) {
		this.question = question;
		this.friends.forgetMessage();
		this.update();
	}

	private void choose(String id) {
		if (!id.equals(this.friends.open())) {
			this.text.setValue("");
		}
		this.question = null;
		this.friends.forgetMessage();
		this.friends.open(id);
		this.update();
		this.wantsToWrite = true;
	}

	private void add() {
		String name = this.name.getValue().strip();
		if (!name.isEmpty()) {
			this.friends.add(name, () -> this.name.setValue(""));
		}
	}

	private void send() {
		String text = this.text.getValue().strip();
		if (text.isEmpty() || this.sending || !this.friends.isOnline()) {
			return;
		}
		String to = this.friends.open();
		this.sending = true;
		this.friends.send(text, () -> {
			if (Objects.equals(to, this.friends.open()) && this.text.getValue().strip().equals(text)) {
				this.text.setValue("");
			}
		});
	}

	private void toggleHidden() {
		FriendList list = this.friends.list();
		if (list != null) {
			this.friends.hide(!list.hidden());
		}
	}

	@Override
	public void tick() {
		if (this.friends.message() != null && ++this.noteFor > NOTE_SHOWN) {
			this.friends.forgetMessage();
			this.noteFor = 0;
		}
		this.update();
		if (this.wantsToWrite && this.isChat()) {
			this.setFocused(this.text);
		}
		this.wantsToWrite = false;
		this.people.tick();
	}

	/** Takes in what is new. It is cheap if nothing is. */
	private void update() {
		if (this.seen == this.friends.changes() && this.question == this.pane.question()) {
			return;
		}
		if (this.seen != this.friends.changes()) {
			// Whatever was asked last has been answered.
			this.sending = false;
			this.noteFor = 0;
		}
		this.partner = this.find();
		if (this.partner == null) {
			this.question = null;
		}
		if (!this.wanted().equals(this.pane)) {
			boolean adds = this.getFocused() == this.name;
			this.rebuildWidgets();
			if (adds) {
				this.setFocused(this.name);
			}
			return;
		}
		this.seen = this.friends.changes();
		boolean online = this.friends.isOnline();
		FriendList list = this.friends.list();
		this.hide.mark(list != null && list.hidden());
		for (HexButton button : List.of(this.hide, this.ask, this.send, this.remove, this.block, this.report)) {
			button.active = online;
		}
		this.showPeople();
		if (this.isChat()) {
			this.showChat();
			if (online && this.partner.unread() > 0 && this.friends.chat() != null) {
				this.friends.read(this.partner.id());
			}
		}
	}

	private void showPeople() {
		List<Friend> all = this.friends.people();
		this.rows.keySet().retainAll(all.stream().map(Friend::id).toList());
		List<Row> rows = new ArrayList<>();
		this.group(rows, all, Relation.ASKING, "friends.asking");
		this.group(rows, all, Relation.FRIEND, "friends");
		this.group(rows, all, Relation.ASKED, "friends.asked");
		this.group(rows, all, Relation.BLOCKED, "friends.blocked");
		this.people.update(rows);
	}

	private void group(List<Row> rows, List<Friend> all, Relation relation, String name) {
		// Those who are there come first, and then those who wrote last.
		List<Friend> group = all.stream().filter(person -> person.is(relation))
				.sorted(Comparator.comparing((Friend person) -> person.presence().state()).reversed()
						.thenComparing(person -> person.last() == null ? 0 : -person.last().id())
						.thenComparing(Friend::name, String.CASE_INSENSITIVE_ORDER)).toList();
		if (group.isEmpty()) {
			return;
		}
		rows.add(new Heading(Texts.of(name)));
		for (Friend person : group) {
			PersonRow row = this.rows.computeIfAbsent(person.id(), id -> new PersonRow(person, this::choose));
			row.update(person, person.id().equals(this.friends.open()));
			rows.add(row);
		}
	}

	private void showChat() {
		Chat chat = this.friends.chat();
		if (chat == this.shownChat) {
			return;
		}
		Chat before = this.shownChat;
		this.shownChat = chat;
		if (chat == null) {
			this.messages.show(List.of());
			return;
		}
		List<Row> rows = new ArrayList<>();
		if (!chat.whole()) {
			rows.add(new ActionRow(Texts.of("friends.older"), Icon.CLOCK, input -> this.friends.loadOlder()));
		}
		List<Message> all = chat.messages();
		if (all.isEmpty()) {
			rows.add(new MessageRow(Texts.of("friends.beginning", this.partner.name()), MessageRow.Side.MIDDLE, false, null));
		}
		DateTimeFormatter day = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM);
		DateTimeFormatter time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT);
		for (int i = 0; i < all.size(); i++) {
			Message message = all.get(i);
			boolean follows = i > 0 && belongTogether(all.get(i - 1), message);
			boolean last = i + 1 == all.size() || !belongTogether(message, all.get(i + 1));
			if (i == 0 || !day(all.get(i - 1)).equals(day(message))) {
				rows.add(new MessageRow(Component.literal(day.format(day(message))), MessageRow.Side.MIDDLE, false, null));
			}
			boolean mine = !message.from().equals(this.partner.id());
			Component at = last ? Component.literal(time.format(Instant.ofEpochMilli(message.at()).atZone(ZoneId.systemDefault()))) : null;
			rows.add(new MessageRow(Component.literal(Friends.plain(message.text())), mine ? MessageRow.Side.RIGHT : MessageRow.Side.LEFT, follows, at));
		}
		boolean older = before != null && !before.messages().isEmpty() && !all.isEmpty() && all.getFirst().id() < before.messages().getFirst().id();
		boolean mine = !all.isEmpty() && !all.getLast().from().equals(this.partner.id());
		// New messages are followed, unless the player has scrolled up to read old ones.
		if (older) {
			this.messages.keepEnd();
		} else if (before == null || this.messages.isAtEnd() || mine) {
			this.messages.goToEnd();
		}
		this.messages.update(rows);
	}

	private static LocalDate day(Message message) {
		return LocalDate.ofInstant(Instant.ofEpochMilli(message.at()), ZoneId.systemDefault());
	}

	private static boolean belongTogether(Message one, Message next) {
		return one.from().equals(next.from()) && next.at() - one.at() < TOGETHER && day(one).equals(day(next));
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics) {
		if (this.minecraft.level == null) {
			this.backdrop.draw(graphics, 0.55f, 0.5f);
		} else {
			Canvas.of(graphics).fill(0, 0, this.width, this.height, 0x40060409);
		}
		this.minecraft.gui.hud.extractDeferredSubtitles();
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		Canvas canvas = Canvas.of(graphics);
		float in = this.entrance.of(canvas, 0);
		float before = canvas.fade(in);
		canvas.move(0, (1 - in) * 8);
		this.drawWindow(canvas);
		Component missing = this.friends.missing();
		if (missing != null) {
			this.drawWords(canvas, missing, (this.window.left() + this.window.right()) / 2f, this.window.width() - 60);
		} else if (!this.isChat()) {
			this.drawPane(canvas);
		} else {
			this.drawName(canvas);
		}
		for (GuiEventListener widget : this.children()) {
			if (widget instanceof Renderable renderable) {
				renderable.extractRenderState(graphics);
			}
		}
		this.drawNote(canvas);
		canvas.moveBack();
		canvas.opacity(before);
	}

	private void drawWindow(Canvas canvas) {
		int left = this.window.left();
		int top = this.window.top();
		int width = this.window.width();
		int height = this.window.height();
		canvas.glow(left, top + 5, width, height, 10, 20, 0x99000000);
		canvas.card(left, top, width, height, 10, 0xD10B0910, Palette.LINE_LIT);
		canvas.fill(left + 1, top + HEAD, width - 2, canvas.hairline(), Palette.LINE_LIT);
		float middle = top + HEAD / 2f;
		canvas.logo(left + EDGE + 11, middle, 22);
		canvas.text(Type.TITLE, this.title, left + EDGE + 26, middle, Palette.WHITE);
		if (!this.pane.isThere()) {
			return;
		}
		canvas.fill(this.right - EDGE, top + HEAD + EDGE, canvas.hairline(), height - HEAD - 2 * EDGE, Palette.LINE);
		FriendList list = this.friends.list();
		if (list != null && list.state() != FriendList.State.ONLINE) {
			boolean waits = list.state() == FriendList.State.CONNECTING;
			Component state = waits || list.reason() == null ? Texts.of("friends.connecting") : Component.literal(list.reason());
			float x = left + EDGE + 26 + canvas.width(Type.TITLE, this.title) + 12;
			canvas.text(Type.BODY, canvas.fit(Type.BODY, state, this.hide.getX() - 6 - x), x, middle, waits ? Palette.MUTED : Palette.WARNING);
		}
	}

	private void drawName(Canvas canvas) {
		float y = this.window.top() + HEAD + EDGE;
		this.drawHead(canvas, this.partner, this.right, y, 18);
		float x = this.right + 26;
		float room = this.remove.getX() - 6 - x;
		canvas.text(Type.STRONG, canvas.fit(Type.STRONG, Component.literal(this.partner.name()), room), x, y + 4.5f, Palette.WHITE);
		canvas.text(Type.SMALL, canvas.fit(Type.SMALL, PersonRow.doing(this.partner.presence()), room), x, y + 14, Palette.MUTED);
	}

	private void drawHead(Canvas canvas, Friend person, float x, float y, int size) {
		canvas.face(Friends.skin(person.id()).get(), x, y, size);
		if (person.is(Relation.FRIEND)) {
			PersonRow.drawPresence(canvas, person.presence(), x + size, y + size);
		}
	}

	/** Without a chat: what there is to choose, or a question. */
	private void drawPane(Canvas canvas) {
		float center = (this.right + this.window.right() - EDGE) / 2f;
		float middle = (this.window.top() + HEAD + this.window.bottom()) / 2f;
		Friend person = this.partner;
		if (person == null) {
			boolean nobody = this.friends.people().stream().noneMatch(friend -> friend.is(Relation.FRIEND));
			this.drawWords(canvas, Texts.of(nobody ? "friends.nobody" : "friends.choose"), center, this.window.right() - this.right - 30);
			return;
		}
		String key = this.question != null ? this.question.words : switch (person.relation()) {
					case ASKING -> "friends.asking.words";
					case ASKED -> "friends.asked.words";
					default -> "friends.blocked.words";
				};
		canvas.face(Friends.skin(person.id()).get(), center - 16, middle - 52, 32);
		float y = middle - 6;
		for (FormattedCharSequence line : canvas.wrap(Type.BODY, Texts.of(key, person.name()), this.window.right() - this.right - 24)) {
			canvas.textCentered(Type.BODY, line, center, y, Palette.TEXT);
			y += canvas.lineHeight(Type.BODY);
		}
	}

	private void drawWords(Canvas canvas, Component words, float center, float room) {
		float y = (this.window.top() + HEAD + this.window.bottom()) / 2f;
		canvas.hexagon(center, y - 22, 32, Paint.of(0xFF2F1D55), Paint.of(0));
		canvas.icon(Icon.USERS, center, y - 22, 15, Palette.PURPLE_LIGHT);
		y += 8;
		for (FormattedCharSequence line : canvas.wrap(Type.BODY, words, Math.min(room, 260))) {
			canvas.textCentered(Type.BODY, line, center, y, Palette.MUTED);
			y += canvas.lineHeight(Type.BODY);
		}
	}

	private void drawNote(Canvas canvas) {
		Component note = this.friends.message();
		if (note == null) {
			return;
		}
		int color = this.friends.isProblem() ? Palette.WARNING : Palette.PURPLE_LIGHT;
		float room = this.window.right() - EDGE - this.right;
		float width = Math.min(room, canvas.width(Type.BODY, note) + 30);
		float x = this.right + (room - width) / 2;
		float y = this.window.bottom() - EDGE - 18 - (this.isChat() ? TextField.HEIGHT + 5 : 0);
		canvas.above();
		canvas.glow(x, y, width, 18, 9, 10, 0xCC000000);
		canvas.card(x, y, width, 18, 6, Palette.SURFACE, Palette.fade(color, 0.4f));
		canvas.hexagon(x + 11, y + 9, 7, Paint.of(color), Paint.of(0));
		canvas.text(Type.BODY, canvas.fit(Type.BODY, note, width - 28), x + 20, y + 9, Palette.TEXT);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		boolean writes = this.getFocused() == this.text || this.getFocused() == this.name;
		if (writes && (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER)) {
			if (this.getFocused() == this.text) {
				this.send();
			} else {
				this.add();
			}
			return true;
		}
		if (event.isEscape() && this.question != null) {
			this.question(null);
			return true;
		}
		if (!writes && OwnKeys.FRIENDS.matches(event)) {
			this.onClose();
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	public void onClose() {
		this.friends.forgetMessage();
		this.minecraft.gui.setScreen(this.parent);
	}
}
