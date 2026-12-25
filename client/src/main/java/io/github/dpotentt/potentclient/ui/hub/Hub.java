package io.github.dpotentt.potentclient.ui.hub;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.dpotentt.potentclient.OwnKeys;
import io.github.dpotentt.potentclient.feature.Feature;
import io.github.dpotentt.potentclient.feature.Features;
import io.github.dpotentt.potentclient.game.Friends;
import io.github.dpotentt.potentclient.ui.OwnScreens;
import io.github.dpotentt.potentclient.ui.Texts;
import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Entrance;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.draw.Motion;
import io.github.dpotentt.potentclient.ui.draw.Paint;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.draw.Type;
import io.github.dpotentt.potentclient.ui.editor.HudEditor;
import io.github.dpotentt.potentclient.ui.friends.FriendsScreen;
import io.github.dpotentt.potentclient.ui.menu.Backdrop;
import io.github.dpotentt.potentclient.ui.widget.Control;
import io.github.dpotentt.potentclient.ui.widget.Heading;
import io.github.dpotentt.potentclient.ui.widget.HexButton;
import io.github.dpotentt.potentclient.ui.widget.KeyRow;
import io.github.dpotentt.potentclient.ui.widget.Row;
import io.github.dpotentt.potentclient.ui.widget.ScrollList;
import io.github.dpotentt.potentclient.ui.widget.TextButton;
import io.github.dpotentt.potentclient.ui.widget.TextField;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.AccessibilityOptionsScreen;
import net.minecraft.client.gui.screens.options.ChatOptionsScreen;
import net.minecraft.client.gui.screens.options.MouseSettingsScreen;
import net.minecraft.client.gui.screens.options.OnlineOptionsScreen;
import net.minecraft.client.gui.screens.options.SkinCustomizationScreen;
import net.minecraft.client.gui.screens.options.SoundOptionsScreen;
import net.minecraft.client.gui.screens.options.controls.ControlsScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/**
 * The window with everything that can be set, over the world or over the main menu: the elements of the HUD, the mods and
 * all settings, with a search through all of it.
 */
public final class Hub extends Screen {
	/** What the buttons at the top of the window lead to. */
	public enum Section {
		MODS, SETTINGS;

		private Component label() {
			return this == MODS ? Texts.of("page.mods") : Component.translatable("options.title");
		}
	}

	/** The pages in their order on the left. */
	public enum Place {
		ALL(Section.MODS), HUD(Section.MODS), SCREEN(Section.MODS), PLAYING(Section.MODS), WORLD(Section.MODS), MODS(Section.MODS),
		CLIENT(Section.SETTINGS), PERFORMANCE(Section.SETTINGS), VIDEO(Section.SETTINGS), SOUND(Section.SETTINGS), CONTROLS(Section.SETTINGS), KEYS(Section.SETTINGS),
		CHAT(Section.SETTINGS), ACCESSIBILITY(Section.SETTINGS), SKIN(Section.SETTINGS), ONLINE(Section.SETTINGS), MORE(Section.SETTINGS),
		COMMUNITY(Section.SETTINGS);

		private final Section section;

		Place(Section section) {
			this.section = section;
		}

		/** Whether there is a gap before it, because something else begins. */
		private boolean startsGroup() {
			return this == MODS || this == VIDEO || this == SKIN || this == COMMUNITY;
		}
	}

	/** Everything about one thing, which has opened from its card and is shown instead of the page. */
	private record Details(Component name, List<Row> rows, double scrolledBefore, @Nullable GuiEventListener focusedBefore, @Nullable Details outer) {
	}

	private static final int KEY_F = 102;
	private static final int KEY_TAB = 9;
	/** The window isn't larger than that, so that the world stays visible around it. */
	private static final int WIDEST = 580;
	private static final int HIGHEST = 350;
	/** The bar with the logo and the sections. */
	private static final int HEAD = 32;
	private static final int EDGE = 8;
	/** The line above the list, with the name of the page and the search. */
	private static final int LINE = 25;
	private static final int GROUP_GAP = 6;
	/** Between the name of the page and the search box, together with what the name is moved to the right. */
	private static final int TITLE_GAP = 16;
	private static final Component SEARCH = Texts.of("search");

	/** Where the player was last in each section, until the game ends. */
	private static final Map<Section, Place> LAST = new EnumMap<>(Section.class);
	private static @Nullable Place last;
	private static @Nullable Hub latest;

	private final @Nullable Screen parent;
	private final Backdrop backdrop = new Backdrop();
	private final Entrance entrance = new Entrance();
	private final Map<Section, TextButton> sections = new EnumMap<>(Section.class);
	private final Map<Place, Page> pages = new EnumMap<>(Place.class);
	private final Map<Place, Tab> tabs = new EnumMap<>(Place.class);
	/** Screens of the game that work for our pages without ever being visible. */
	private final Set<Screen> hidden = Collections.newSetFromMap(new IdentityHashMap<>());
	private final ScrollList list = new ScrollList(CommonComponents.EMPTY);
	private final HexButton back = new HexButton(0, 0, Icon.BACK, CommonComponents.GUI_BACK, input -> this.closeDetails());
	private final HexButton done = new HexButton(0, 0, Icon.CLOSE, CommonComponents.GUI_DONE, input -> this.onClose());
	private final HexButton friends = new HexButton(0, 0, Icon.CHAT, Texts.of("friends.open"), input -> this.minecraft.gui.setScreen(new FriendsScreen(this)))
			.count(Friends.get()::news);
	private final Motion pageIn = new Motion(0, 0.07f);
	private KeysPage keys;
	private Place place;
	private @Nullable Details details;
	/** The names on the pages come from here. The game makes a new one when it has loaded a language or a resource pack. */
	private Language texts = Language.getInstance();
	private String searched = "";
	private boolean nothingFound;
	private @Nullable TextField search;
	private ScreenRectangle window = ScreenRectangle.empty();
	private int contentLeft;
	private int contentRight;
	private boolean showsName;
	/** Whether the player only wanted to see one thing, and goes back to the game after it. */
	private boolean isOnlyDetails;

	/** @param parent the screen to go back to, or nothing for the game */
	public Hub(@Nullable Screen parent, Place place) {
		super(Component.translatable("options.title"));
		this.parent = parent;
		this.place = place;
		this.keys = new KeysPage(this.minecraft.options);
		this.makePages();
	}

	/** @return one that only shows the waypoints of this world, and is gone after that */
	public static Hub ofWaypoints() {
		Hub hub = new Hub(null, Place.PLAYING);
		hub.openDetails(Features.WAYPOINTS.name(), hub.waypoints());
		hub.isOnlyDetails = true;
		return hub;
	}

	private List<Row> waypoints() {
		return WaypointRows.all(this, this::waypoints);
	}

	/** @return where the player was last since the game started, or the first page */
	public static Place lastPlace() {
		return last == null ? Place.ALL : last;
	}

	/** @return where the player was last in this section, or a good place to begin */
	public static Place lastPlace(Section section) {
		return LAST.getOrDefault(section, section == Section.MODS ? Place.ALL : Place.VIDEO);
	}

	/** @return the hub that a screen works for without being visible itself, or nothing */
	public static @Nullable Hub behind(Screen screen) {
		return latest != null && latest.hidden.contains(screen) ? latest : null;
	}

	/** Without the dots that the game puts behind the names of other screens. */
	static Component name(String key) {
		return Texts.withoutDots(Component.translatable(key));
	}

	private void makePages() {
		Minecraft game = this.minecraft;
		Options options = game.options;
		this.keys = new KeysPage(options);
		HudPage hud = new HudPage(this);
		ModsPage mods = new ModsPage(this);
		FeaturePage screen = new FeaturePage(this, Feature.Group.SCREEN, Icon.MONITOR);
		FeaturePage playing = new FeaturePage(this, Feature.Group.PLAYING, Icon.GAMEPAD);
		FeaturePage world = new FeaturePage(this, Feature.Group.WORLD, Icon.GLOBE);
		this.pages.put(Place.ALL, new AllPage(hud, List.of(screen, playing, world), mods));
		this.pages.put(Place.SCREEN, screen);
		this.pages.put(Place.PLAYING, playing);
		this.pages.put(Place.WORLD, world);
		this.pages.put(Place.HUD, hud);
		this.pages.put(Place.MODS, mods);
		this.pages.put(Place.CLIENT, new ClientPage());
		this.pages.put(Place.PERFORMANCE, new PerformancePage(this));
		this.pages.put(Place.KEYS, this.keys);
		this.pages.put(Place.VIDEO, new VideoPage(this, game));
		this.pages.put(Place.SOUND, new GamePage(this, Icon.SPEAKER, "options.sounds",
				List.of(() -> new SoundOptionsScreen(this, options))));
		this.pages.put(Place.CONTROLS, new GamePage(this, Icon.GAMEPAD, "options.controls",
				List.of(() -> new ControlsScreen(this, options), () -> new MouseSettingsScreen(this, options))));
		this.pages.put(Place.CHAT, new GamePage(this, Icon.CHAT, "options.chat",
				List.of(() -> new ChatOptionsScreen(this, options))));
		this.pages.put(Place.ACCESSIBILITY, new GamePage(this, Icon.PERSON, "options.accessibility",
				List.of(() -> new AccessibilityOptionsScreen(this, options))));
		this.pages.put(Place.SKIN, new GamePage(this, Icon.SHIRT, "options.skinCustomisation",
				List.of(() -> new SkinCustomizationScreen(this, options))));
		this.pages.put(Place.ONLINE, new GamePage(this, Icon.USERS, "options.online",
				List.of(() -> new OnlineOptionsScreen(this, options))));
		this.pages.put(Place.MORE, new MorePage(this, game));
		this.pages.put(Place.COMMUNITY, new CommunityPage(this));
		this.tabs.clear();
		this.pages.forEach((where, page) -> this.tabs.put(where, new Tab(page, () -> this.open(where))));
		for (Section section : Section.values()) {
			this.sections.put(section, new TextButton(section.label(), false, input -> this.open(lastPlace(section))));
		}
	}

	/** A line for one of the keys, outside of the page with all of them. */
	KeyRow keyRow(KeyMapping key) {
		return this.keys.another(key);
	}

	/** Lets a screen of the game make its buttons without ever being visible. */
	void build(Screen screen) {
		this.hidden.add(screen);
		screen.width = this.width;
		screen.height = this.height;
		screen.init();
	}

	@Override
	public void added() {
		super.added();
		OwnScreens.waitForMouse();
		latest = this;
		this.entrance.restart();
		this.pages.values().forEach(Page::comeBack);
	}

	/** The game also calls this when it has finished loading something. */
	@Override
	public void init() {
		if (this.texts != Language.getInstance()) {
			this.texts = Language.getInstance();
			this.leavePages();
			this.details = null;
			this.makePages();
		}
		boolean wide = this.width >= 400;
		int margin = Math.clamp(Math.min(this.width, this.height) / 24, 4, 40);
		int width = Math.min(this.width - 2 * margin, WIDEST);
		int height = Math.min(this.height - 2 * margin, HIGHEST);
		this.window = new ScreenRectangle((this.width - width) / 2, (this.height - height) / 2, width, height);
		int left = this.window.left() + EDGE;
		int top = this.window.top() + HEAD + EDGE;
		int bottom = this.window.bottom() - EDGE;

		Component edit = Texts.of("hud.edit");
		int side = wide ? Math.clamp(Math.max(this.widestTab(), TextButton.widthOf(edit)), 90, Math.min(150, width * 3 / 10)) : Tab.ICON_ONLY;
		this.contentLeft = left + side + (wide ? 14 : 9);
		this.contentRight = this.window.right() - EDGE - 2;
		this.placeHead(left, wide);
		Control editor = wide ? new TextButton(edit, true, input -> this.openEditor())
				: new HexButton(0, 0, Icon.PENCIL, edit, input -> this.openEditor());
		int editorHeight = wide ? TextButton.HEIGHT : HexButton.SIZE;
		this.placeTabs(left, top, side, bottom - editorHeight - EDGE);
		editor.place(left, bottom - editorHeight, side, editorHeight);
		this.addRenderableWidget(editor);
		this.placeContent(top);
		this.addRenderableWidget(this.friends);
		this.addRenderableWidget(this.done);
		this.show(false);
	}

	private void placeHead(int left, boolean wide) {
		this.done.setPosition(this.window.right() - EDGE - HexButton.SIZE, this.window.top() + (HEAD - HexButton.SIZE) / 2);
		this.friends.setPosition(this.done.getX() - HexButton.SIZE - 4, this.done.getY());
		int nameEnd = left + 26 + (int) Math.ceil(Canvas.measure(Type.TITLE, Texts.of("name")));
		int x = wide ? Math.max(this.contentLeft, nameEnd + 12) : left + 28;
		this.showsName = wide;
		for (TextButton section : this.sections.values()) {
			int width = TextButton.widthOf(section.getMessage()) + (wide ? 14 : 0);
			section.place(x, this.window.top() + (HEAD - TextButton.HEIGHT) / 2, width, TextButton.HEIGHT);
			this.addRenderableWidget(section);
			x += width + 6;
		}
	}

	private void placeTabs(int left, int top, int width, int bottom) {
		for (Section section : Section.values()) {
			List<Place> places = this.tabs.keySet().stream().filter(where -> where.section == section).toList();
			int gaps = (int) places.stream().filter(Place::startsGroup).count() * GROUP_GAP;
			int step = Math.clamp((bottom - top - gaps) / places.size(), 11, 21);
			int y = top;
			for (Place where : places) {
				y += where.startsGroup() ? GROUP_GAP : 0;
				Tab tab = this.tabs.get(where);
				tab.place(left, y, width, step - 1);
				this.addRenderableWidget(tab);
				y += step;
			}
		}
	}

	private void placeContent(int top) {
		int content = this.contentRight - this.contentLeft;
		this.back.setPosition(this.contentLeft, top - (HexButton.SIZE - TextField.HEIGHT) / 2);
		this.addRenderableWidget(this.back);
		TextField before = this.search;
		this.search = new TextField(SEARCH, Icon.SEARCH, 40, this::search);
		// The search box makes room for the longest name of a page, as far as it can.
		int searchWidth = Math.clamp(content - TITLE_GAP - this.widestName(), 64, Math.clamp(content / 3, 84, 130));
		this.search.place(this.contentRight - searchWidth, top, searchWidth);
		// Only now, because the field scrolls to the end of a text that is wider than itself.
		this.search.setValue(before == null ? this.searched : before.getValue());
		this.addRenderableWidget(this.search);
		int listTop = top + LINE;
		this.list.place(this.contentLeft, listTop, content + ScrollList.BAR_ROOM, this.window.bottom() - 2 - listTop);
		this.addRenderableWidget(this.list);
	}

	private int widestName() {
		double widest = 0;
		for (Page page : this.pages.values()) {
			widest = Math.max(widest, Canvas.measure(Type.TITLE, page.name()));
		}
		return (int) Math.ceil(widest);
	}

	private int widestTab() {
		int widest = 0;
		for (Tab tab : this.tabs.values()) {
			widest = Math.max(widest, tab.wantedWidth());
		}
		return widest;
	}

	/** Shows another page. */
	public void open(Place where) {
		this.isOnlyDetails = false;
		this.place = where;
		last = where;
		LAST.put(where.section, where);
		this.leaveDetails();
		this.searched = "";
		if (this.search != null) {
			this.search.setValue("");
		}
		this.show(true);
	}

	/** Back to the editor that the window was opened from, or on to one that comes back to the window. */
	private void openEditor() {
		if (this.parent instanceof HudEditor) {
			this.onClose();
		} else {
			this.minecraft.gui.setScreen(new HudEditor(this));
		}
	}

	private void search(String text) {
		String wanted = text.strip().toLowerCase(Locale.ROOT);
		if (!wanted.equals(this.searched)) {
			this.isOnlyDetails = false;
			this.leaveDetails();
			this.searched = wanted;
			this.show(true);
		}
	}

	/** Shows everything about one of the cards, until the player goes back. */
	void openDetails(Component name, List<Row> rows) {
		this.leaveDetails();
		this.details = new Details(name, rows, this.list.scrollAmount(), this.list.getFocused(), null);
		this.show(true);
		if (this.minecraft.getLastInputType().isKeyboard()) {
			rows.stream().filter(Row::isActive).findFirst().ifPresent(this::focus);
		}
	}

	/** Shows something that belongs to what is shown now, and going back leads there again. */
	void openDeeper(Component name, List<Row> rows) {
		Details outer = this.details;
		if (outer == null) {
			this.openDetails(name, rows);
			return;
		}
		outer.rows().forEach(Row::leave);
		this.details = new Details(name, rows, this.list.scrollAmount(), this.list.getFocused(), outer);
		this.show(true);
		if (this.minecraft.getLastInputType().isKeyboard()) {
			rows.stream().filter(Row::isActive).findFirst().ifPresent(this::focus);
		}
	}

	/** The same card, but its values are others now. */
	void changeDetails(List<Row> rows) {
		if (this.details != null) {
			this.details = new Details(this.details.name(), rows, this.details.scrolledBefore(), this.details.focusedBefore(), this.details.outer());
			this.show(false);
		}
	}

	private void closeDetails() {
		Details left = this.details;
		if (this.isOnlyDetails && (left == null || left.outer() == null)) {
			this.onClose();
			return;
		}
		if (left != null) {
			this.leaveDetails();
			this.details = left.outer();
			this.show(true);
			this.list.jumpTo(left.scrolledBefore());
			if (left.focusedBefore() != null && this.minecraft.getLastInputType().isKeyboard()) {
				this.focus(left.focusedBefore());
			}
		}
	}

	private void leaveDetails() {
		if (this.details != null) {
			this.details.rows().forEach(Row::leave);
			this.details = null;
		}
	}

	private void focus(GuiEventListener row) {
		this.setFocused(this.list);
		this.list.setFocused(row);
	}

	/** @param anew whether other rows are shown than before */
	private void show(boolean anew) {
		this.sections.forEach((section, button) -> button.main(section == this.place.section));
		this.tabs.forEach((where, tab) -> {
			tab.show(where.section == this.place.section);
			tab.choose(where == this.place && this.searched.isEmpty());
		});
		this.back.show(this.details != null);
		if (this.details == null && this.getFocused() == this.back) {
			this.clearFocus();
		}
		List<Row> rows = this.details != null ? this.details.rows() : this.searched.isEmpty() ? this.page().rows() : this.found();
		if (this.page() instanceof GamePage page) {
			page.see();
		}
		this.nothingFound = rows.isEmpty() && !this.searched.isEmpty();
		if (anew) {
			this.list.show(rows);
			this.pageIn.set(0);
		} else {
			this.list.update(rows);
		}
	}

	/** Whether the player sees rows of this page now. */
	boolean shows(Page page) {
		return this.details == null && (this.page() == page || !this.searched.isEmpty());
	}

	/** What the page has to say is something else now. */
	void fillAgain(Page page) {
		page.leave();
		page.forget();
		if (this.shows(page)) {
			this.show(false);
		}
	}

	private Page page() {
		return this.pages.get(this.place);
	}

	/** The rows of all pages that have the words in their names, and after them those that explain them. */
	private List<Row> found() {
		String[] words = this.searched.split("\\s+");
		List<Row> found = new ArrayList<>();
		for (int quality = 2; quality > 0; quality--) {
			for (Map.Entry<Place, Page> entry : this.pages.entrySet()) {
				if (entry.getKey() == Place.ALL) {
					// Everything there is on another page as well.
					continue;
				}
				Page page = entry.getValue();
				int wanted = quality;
				List<Row> rows = page.rows().stream().filter(row -> row.matches(words) == wanted).toList();
				if (!rows.isEmpty()) {
					found.add(new Heading(page.name()));
					found.addAll(rows);
					if (page instanceof GamePage of) {
						of.see();
					}
				}
			}
		}
		return found;
	}

	@Override
	public void tick() {
		for (Page page : this.pages.values()) {
			if (page.isMade()) {
				page.tick();
			}
		}
		this.list.tick();
	}

	/** The world stays visible, also because some of the settings change how it looks. */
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
		float shown = this.pageIn.to(canvas, 1);
		for (GuiEventListener widget : this.children()) {
			if (widget != this.list && widget instanceof Renderable renderable) {
				renderable.extractRenderState(graphics);
			}
		}
		float whole = canvas.fade(shown);
		canvas.move(0, (1 - shown) * 5);
		this.list.extractRenderState(graphics);
		canvas.moveBack();
		canvas.opacity(whole);
		if (this.nothingFound) {
			canvas.textCentered(Type.BODY, Texts.of("search.nothing"), (this.contentLeft + this.contentRight) / 2f,
					this.list.getY() + 30, Palette.MUTED);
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
		float column = (this.list.getX() + this.window.left() + EDGE + this.tabs.get(this.place).getWidth()) / 2f;
		canvas.fill(column, top + HEAD + EDGE, canvas.hairline(), height - HEAD - 2 * EDGE, Palette.LINE);
		float middle = top + HEAD / 2f;
		canvas.logo(left + EDGE + 11, middle, 22);
		if (this.showsName) {
			canvas.text(Type.TITLE, Texts.of("name"), left + EDGE + 26, middle, Palette.WHITE);
		}
		if (this.search != null) {
			float x = this.contentLeft + (this.details == null ? 2 : HexButton.SIZE + 7);
			canvas.text(Type.TITLE, canvas.fit(Type.TITLE, this.shownName(), this.search.getX() - TITLE_GAP - x), x,
					this.search.getY() + TextField.HEIGHT / 2f, Palette.WHITE);
		}
	}

	private Component shownName() {
		return this.details != null ? this.details.name() : this.searched.isEmpty() ? this.page().name() : SEARCH;
	}

	private void drawNote(Canvas canvas) {
		Component note = this.page().note();
		if (note == null) {
			return;
		}
		float room = this.contentRight - this.contentLeft;
		float width = Math.min(room, canvas.width(Type.BODY, note) + 30);
		float x = this.contentLeft + (room - width) / 2;
		float y = this.window.bottom() - 26;
		canvas.above();
		canvas.glow(x, y, width, 18, 9, 10, 0xCC000000);
		canvas.card(x, y, width, 18, 6, 0xFF2A2013, 0x66F5B841);
		canvas.hexagon(x + 11, y + 9, 7, Paint.of(Palette.WARNING), Paint.of(0));
		canvas.text(Type.BODY, canvas.fit(Type.BODY, note, width - 28), x + 20, y + 9, Palette.TEXT);
	}

	/** The narrator says where the player is. */
	@Override
	public Component getNarrationMessage() {
		return CommonComponents.joinForNarration(this.place.section.label(), this.shownName());
	}

	/** The next key belongs to the row that waits for one, whatever else it could do. */
	//? if >=26.3
	@Override
	public boolean isInputCaptured() {
		return this.keys.isListening() || super.isInputCaptured();
	}
	//? else
	//- public boolean isInputCaptured() {
	//- 	return this.keys.isListening() || this.search != null && this.search.canConsumeInput()
	//- 			|| this.list.getFocused() instanceof io.github.dpotentt.potentclient.ui.widget.NameRow row && this.getFocused() == this.list && row.isFocused();
	//- }
	//? end

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (this.keys.isListening()) {
			this.keys.take(InputConstants.Type.MOUSE.getOrCreate(event.button()));
			return true;
		}
		boolean used = super.mouseClicked(event, doubleClick);
		return GraphicsWarning.showIfNeeded(this.minecraft, this) || used;
	}

	/** On the page with the video settings, the wheel and the Ctrl key change the GUI scale, as in the game. */
	@Override
	public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
		if (this.minecraft.hasControlDown() && this.page() instanceof VideoPage video) {
			return video.scrollWithControl(x, y, scrollX, scrollY);
		}
		return super.mouseScrolled(x, y, scrollX, scrollY);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (this.keys.isListening()) {
			InputConstants.Key key = event.isEscape() ? InputConstants.UNKNOWN : InputConstants.getKey(event);
			if (event.isEscape() || !key.equals(InputConstants.UNKNOWN)) {
				this.keys.take(key);
			}
			return true;
		}
		if ((OwnKeys.MENU.matches(event) || OwnKeys.WINDOW.matches(event)) && !this.isInputCaptured()) {
			// The key that has opened everything also closes everything.
			this.leaveTo(this.parent instanceof HudEditor editor ? editor.parent() : this.parent);
			return true;
		}
		if (event.hasControlDownWithQuirk() && event.shortcutKey() == KEY_F && this.search != null) {
			this.setFocused(this.search);
			return true;
		}
		if (event.hasControlDownWithQuirk() && event.shortcutKey() == KEY_TAB) {
			Place[] places = Place.values();
			this.open(places[Math.floorMod(this.place.ordinal() + (event.hasShiftDown() ? -1 : 1), places.length)]);
			return true;
		}
		if (event.isEscape() && this.details != null) {
			this.closeDetails();
			return true;
		}
		if (event.isEscape() && this.search != null && !this.search.getValue().isEmpty()) {
			this.search.setValue("");
			return true;
		}
		boolean used = super.keyPressed(event);
		return GraphicsWarning.showIfNeeded(this.minecraft, this) || used;
	}

	/** After the window, the GUI scale or the language has changed, the keyboard is still at the same row. */
	@Override
	protected void rebuildWidgets() {
		GuiEventListener row = this.getFocused() == this.list ? this.list.getFocused() : null;
		int at = row == null ? -1 : this.list.children().indexOf(row);
		super.rebuildWidgets();
		List<? extends GuiEventListener> rows = this.list.children();
		// Rows in another language are new ones, but a page has them in the same order.
		if (at >= 0 && at < rows.size() && (rows.contains(row) || this.searched.isEmpty())) {
			this.focus(rows.contains(row) ? row : rows.get(at));
		}
	}

	private void leavePages() {
		// An element of the HUD changes before its page saves it.
		if (this.details != null) {
			this.details.rows().forEach(Row::leave);
		}
		this.pages.values().forEach(Page::leave);
	}

	@Override
	public void onClose() {
		this.leaveTo(this.parent);
	}

	private void leaveTo(@Nullable Screen next) {
		this.leavePages();
		this.minecraft.getWindow().changeFullscreenVideoMode();
		this.minecraft.gui.setScreen(next);
		latest = null;
	}

	/** Also called when another screen opens on top, and the player comes back later. */
	@Override
	public void removed() {
		this.leavePages();
		this.minecraft.options.save();
	}
}
