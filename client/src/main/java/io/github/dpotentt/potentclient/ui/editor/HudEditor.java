package io.github.dpotentt.potentclient.ui.editor;

import io.github.dpotentt.potentclient.OwnKeys;
import io.github.dpotentt.potentclient.PotentClient;
import io.github.dpotentt.potentclient.hud.HudBox;
import io.github.dpotentt.potentclient.hud.HudFrame;
import io.github.dpotentt.potentclient.hud.HudItem;
import io.github.dpotentt.potentclient.hud.HudLayout;
import io.github.dpotentt.potentclient.hud.HudSize;
import io.github.dpotentt.potentclient.hud.PotentHud;
import io.github.dpotentt.potentclient.hud.Spot;
import io.github.dpotentt.potentclient.ui.OwnScreens;
import io.github.dpotentt.potentclient.ui.Texts;
import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Entrance;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.draw.Motion;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.draw.Type;
import io.github.dpotentt.potentclient.ui.hub.Hub;
import io.github.dpotentt.potentclient.ui.menu.Backdrop;
import io.github.dpotentt.potentclient.ui.widget.Control;
import io.github.dpotentt.potentclient.ui.widget.HexButton;
import io.github.dpotentt.potentclient.ui.widget.Row;
import io.github.dpotentt.potentclient.ui.widget.ScrollList;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.jspecify.annotations.Nullable;

/**
 * What the right Shift key opens over the world: buttons in the middle that lead to the mods and the settings, and around
 * them the elements of the HUD, which can be arranged with the mouse or with the keyboard.
 */
public final class HudEditor extends Screen {
	//? if >=26.3
	private static final int KEY_Y = 'y';
	private static final int KEY_Z = 'z';
	//? else
	//- private static final int KEY_Y = com.mojang.blaze3d.platform.InputConstants.KEY_Y;
	//- private static final int KEY_Z = com.mojang.blaze3d.platform.InputConstants.KEY_Z;
	//? end
	/** How close things have to be to line up, in real pixels. */
	private static final float REACH = 10;
	/** In the middle: the logo, the name, the large buttons and the text below them. */
	private static final int LOGO = 46;
	private static final int TILES = LOGO + 28;
	private static final int TILE_GAP = 6;
	private static final int WIDE_TILE = 116;
	private static final int ALL_TILES = WIDE_TILE + 2 * (TILE_GAP + Tile.HEIGHT);
	private static final int BELOW_TILES = 9;
	private static final int TEXT = 224;
	private static final int TOOL_GAP = 2;
	private static final int PANEL = 196;
	private static final int HEAD = 30;
	/** Free space around the card at the side. */
	private static final int EDGE = 8;
	private static final HudBox NOWHERE = new HudBox(0, 0, 0, 0);
	/** For elements that have nothing to show or don't work. */
	private static final HudSize UNKNOWN = new HudSize(64, 16);

	/** What is open at the side of the screen. */
	private enum Side {
		NOTHING, LIST, OPTIONS
	}

	private final @Nullable Screen parent;
	private final HudLayout layout = PotentHud.layout();
	private final History history = new History(this.layout);
	private final Backdrop backdrop = new Backdrop();
	private final Map<HudItem, Handle> handles = new IdentityHashMap<>();
	private final Entrance entrance = new Entrance();
	private final Motion hidden = new Motion(0, 0.05f);
	private final Motion blockX = new Motion(0, 0.05f);
	private final Motion blockY = new Motion(0, 0.05f);

	private final Tile hud = new Tile(Texts.of("page.hud"), Icon.LAYOUT, () -> this.openWindow(Hub.Place.HUD));
	private final Tile mods = new Tile(Texts.of("page.mods"), null, () -> this.openWindow(Hub.lastPlace(Hub.Section.MODS)));
	private final Tile settings = new Tile(Component.translatable("options.title"), Icon.SLIDERS,
			() -> this.openWindow(Hub.lastPlace(Hub.Section.SETTINGS)));
	private final HexButton list = button(Icon.LAYERS, "hud.elements", this::openList);
	private final HexButton undo = button(Icon.UNDO, "hud.undo", this::undo);
	private final HexButton redo = button(Icon.REDO, "hud.redo", this::redo);
	private final HexButton snap = button(Icon.MAGNET, "hud.snap", this::toggleSnapping);
	private final HexButton restart = button(Icon.RESTART, "hud.reset_all", this::resetAll);
	private final HexButton done = new HexButton(0, 0, Icon.CLOSE, CommonComponents.GUI_DONE, input -> this.onClose());
	private final HexButton back = button(Icon.CLOSE, "hud.close", this::closeSide);
	private final ScrollList rows = new ScrollList(CommonComponents.EMPTY);
	private final ItemOptions.Changes changes = new ItemOptions.Changes() {
		@Override
		public void before(String what, boolean step) {
			HudEditor.this.history.remember(step ? what + HudEditor.this.moves++ : what);
		}

		@Override
		public void spot(String what, HudItem item, UnaryOperator<Spot> change) {
			HudEditor.this.change(what, item, change);
		}

		@Override
		public void after(HudItem item) {
			HudEditor.this.changedElsewhere();
		}
	};

	private Side side = Side.NOTHING;
	private boolean cameFromList;
	private @Nullable HudItem chosen;
	private boolean isMoving;
	private int moves;
	/** What an element lines up with at the moment, or not a number. */
	private float lineX = Float.NaN;
	private float lineY = Float.NaN;
	/** The card at the side, while it is open. */
	private HudBox card = NOWHERE;
	/** Where the block in the middle goes, or nothing if it has to look for a place. */
	private @Nullable HudBox block;
	/** Whether it does without the logo, because there is no room for it that isn't taken by an element. */
	private boolean isSmall;
	private int textWidth;
	private int textHeight;
	private boolean glides;
	/** The same for the small buttons in the corner. */
	private @Nullable HudBox corner;

	/** @param parent the screen to go back to, or nothing for the game */
	public HudEditor(@Nullable Screen parent) {
		super(Texts.of("hud.editor"));
		this.parent = parent;
	}

	private static HexButton button(Icon icon, String name, Runnable action) {
		return new HexButton(0, 0, icon, Texts.of(name), input -> action.run());
	}

	/** @return the screen that this one goes back to, or nothing for the game */
	public @Nullable Screen parent() {
		return this.parent;
	}

	@Override
	public void added() {
		super.added();
		OwnScreens.waitForMouse();
		this.entrance.restart();
	}

	@Override
	public void init() {
		this.card = NOWHERE;
		this.block = null;
		this.corner = null;
		this.glides = false;
		if (this.side == Side.NOTHING) {
			// They get their places when it is known how large the text is.
			this.tiles().forEach(this::addWidget);
			this.tools().forEach(this::addWidget);
		} else {
			this.placeSide();
		}
		// The uppermost gets the mouse first.
		for (HudItem item : this.layout.items().reversed()) {
			if (item.spot().visible()) {
				this.addWidget(this.handles.computeIfAbsent(item, wanted -> new Handle(this, wanted)));
			}
		}
		this.updateButtons();
	}

	private List<Tile> tiles() {
		return List.of(this.hud, this.mods, this.settings);
	}

	/** The small buttons. Most of them are only good for something if there are elements. */
	private List<HexButton> tools() {
		return this.layout.items().isEmpty() ? List.of(this.done)
				: List.of(this.list, this.undo, this.redo, this.snap, this.restart, this.done);
	}

	/** The window can also be what this screen was opened from. */
	private void openWindow(Hub.Place place) {
		if (this.parent instanceof Hub hub) {
			hub.open(place);
			this.minecraft.gui.setScreen(hub);
		} else {
			this.minecraft.gui.setScreen(new Hub(this, place));
		}
	}

	/** Where the element isn't, if it is about one. */
	private void placeSide() {
		int width = Math.min(PANEL, this.width - 2 * EDGE);
		int x = this.width - EDGE - width;
		if (this.side == Side.OPTIONS && this.chosen != null) {
			Handle handle = this.handles.get(this.chosen);
			if (handle != null && handle.box().left() + handle.box().width() / 2 > this.width / 2f) {
				x = EDGE;
			}
		}
		this.back.setPosition(x + width - HexButton.SIZE - 5, EDGE + (HEAD - HexButton.SIZE) / 2);
		this.addWidget(this.back);
		this.placeRows(x, width, this.rows.getHeight());
		this.addWidget(this.rows);
	}

	private void placeRows(int x, int width, int height) {
		this.card = new HudBox(x, EDGE, width, HEAD + height + 1);
		this.rows.place(x + 7, EDGE + HEAD, width - 9, height);
	}

	/** The widgets are where they belong again, and the keyboard is still at the same one. */
	@Override
	protected void rebuildWidgets() {
		GuiEventListener focused = this.getFocused();
		GuiEventListener row = focused == this.rows ? this.rows.getFocused() : null;
		super.rebuildWidgets();
		if (focused != null && this.children().contains(focused)) {
			this.setFocused(focused);
			if (row != null && this.rows.children().contains(row)) {
				this.rows.setFocused(row);
			}
		}
	}

	private void updateButtons() {
		this.undo.active = this.history.canUndo();
		this.redo.active = this.history.canRedo();
		this.snap.mark(PotentClient.settings().hudSnapping);
	}

	@Nullable HudItem chosen() {
		return this.chosen;
	}

	/** Whether the mouse is on something that is above the elements. */
	private boolean isOnCard(double x, double y) {
		if (this.side == Side.NOTHING) {
			return isOn(this.tiles(), x, y) || isOn(this.tools(), x, y);
		}
		return x >= this.card.left() && x < this.card.right() && y >= this.card.top() && y < this.card.bottom();
	}

	private static boolean isOn(List<? extends Control> buttons, double x, double y) {
		return buttons.stream().anyMatch(button -> x >= button.getX() && x < button.getRight() && y >= button.getY() && y < button.getBottom());
	}

	/** Whether the mouse can't reach this one here, because a card or another element is above it. */
	boolean isCovered(Handle handle, double x, double y) {
		if (this.isMoving) {
			return handle.item() != this.chosen;
		}
		if (this.isOnCard(x, y)) {
			return true;
		}
		for (HudItem item : this.layout.items().reversed()) {
			if (item == handle.item()) {
				return false;
			}
			Handle above = this.handles.get(item);
			if (above != null && item.spot().visible() && above.contains(x, y)) {
				return true;
			}
		}
		return false;
	}

	void choose(HudItem item) {
		if (this.chosen != item) {
			this.chosen = item;
			if (this.side == Side.OPTIONS) {
				this.showOptions(item);
			}
		}
	}

	private void openList() {
		this.side = Side.LIST;
		this.rows.show(this.listRows());
		this.rebuildWidgets();
		this.opened();
	}

	void openOptions(HudItem item) {
		this.cameFromList |= this.side == Side.LIST;
		this.side = Side.OPTIONS;
		this.chosen = item;
		this.showOptions(item);
		this.opened();
	}

	private void showOptions(HudItem item) {
		this.rows.show(ItemOptions.rows(item, this.changes));
		this.rebuildWidgets();
	}

	/** The keyboard goes on with what has just been opened. */
	private void opened() {
		if (this.minecraft.getLastInputType().isKeyboard() && !this.rows.rows().isEmpty()) {
			this.setFocused(this.rows);
			this.rows.setFocused(this.rows.rows().getFirst());
		}
	}

	private void closeSide() {
		boolean toList = this.side == Side.OPTIONS && this.cameFromList;
		this.cameFromList = false;
		if (toList) {
			this.openList();
		} else {
			this.side = Side.NOTHING;
			this.rebuildWidgets();
		}
	}

	private List<Row> listRows() {
		List<Row> made = new ArrayList<>();
		this.layout.items().stream().sorted(Comparator.comparing(item -> item.element().name().getString(), String.CASE_INSENSITIVE_ORDER))
				.forEach(item -> made.add(new ItemRow(item, () -> ItemOptions.toggle(item, this.changes), () -> this.openOptions(item))));
		return made;
	}

	/** Changes the place of an element, so that it can be undone. @param what the same for small steps that belong together */
	void change(String what, HudItem item, UnaryOperator<Spot> change) {
		Spot before = item.spot();
		Spot after = change.apply(before);
		if (!after.equals(before)) {
			this.history.remember(what + ":" + item.id());
			item.spot(after);
			if (after.visible() != before.visible()) {
				this.rebuildWidgets();
			}
		}
	}

	void nudge(HudItem item, float x, float y) {
		Handle handle = this.handles.get(item);
		if (handle != null) {
			HudBox box = handle.box();
			this.change("nudge", item, spot -> spot.movedTo(this.inside(box.at(box.left() + x, box.top() + y)), this.width, this.height));
			if (this.block != null && Room.hidden(handle.wholeBox(), this.block) > 0
					|| this.corner != null && Room.hidden(handle.wholeBox(), this.corner) > 0) {
				this.block = null;
				this.corner = null;
			}
		}
	}

	void startMoving(HudItem item) {
		this.isMoving = true;
		this.history.remember("move:" + this.moves++);
		this.layout.toTop(item);
	}

	/** @param to   where it should be
	 *  @param snaps whether it may go a little further, to a place where it lines up with something */
	void move(HudItem item, HudBox to, boolean snaps) {
		this.lineX = Float.NaN;
		this.lineY = Float.NaN;
		HudBox place = to;
		if (snaps && PotentClient.settings().hudSnapping) {
			List<Snapping.Span> across = new ArrayList<>();
			List<Snapping.Span> down = new ArrayList<>();
			for (Handle other : this.handles.values()) {
				if (other.item() != item && other.item().spot().visible()) {
					across.add(new Snapping.Span(other.box().left(), other.box().right()));
					down.add(new Snapping.Span(other.box().top(), other.box().bottom()));
				}
			}
			float reach = REACH / this.minecraft.getWindow().getGuiScale();
			Snapping.Place x = Snapping.find(to.left(), to.width(), this.width, reach, across);
			Snapping.Place y = Snapping.find(to.top(), to.height(), this.height, reach, down);
			this.lineX = x.line();
			this.lineY = y.line();
			place = to.at(x.start(), y.start());
		}
		item.spot(item.spot().movedTo(this.inside(place), this.width, this.height));
	}

	private HudBox inside(HudBox box) {
		return box.at(Math.clamp(box.left(), 0, Math.max(0, this.width - box.width())),
				Math.clamp(box.top(), 0, Math.max(0, this.height - box.height())));
	}

	void stopMoving() {
		this.isMoving = false;
		this.lineX = Float.NaN;
		this.lineY = Float.NaN;
		// The element is above the others now.
		this.rebuildWidgets();
	}

	private void undo() {
		this.history.undo();
		this.changedElsewhere();
	}

	private void redo() {
		this.history.redo();
		this.changedElsewhere();
	}

	private void resetAll() {
		this.history.remember("reset:" + this.moves++);
		this.layout.reset();
		this.changedElsewhere();
	}

	private void toggleSnapping() {
		PotentClient.settings().hudSnapping ^= true;
		PotentClient.settingsChanged();
		this.updateButtons();
	}

	/** Anything can be different now. */
	private void changedElsewhere() {
		if (this.side == Side.LIST) {
			this.rows.update(this.listRows());
		} else if (this.side == Side.OPTIONS && this.chosen != null) {
			this.rows.update(ItemOptions.rows(this.chosen, this.changes));
		}
		this.rebuildWidgets();
	}

	@Override
	public void tick() {
		this.rows.tick();
		this.updateButtons();
	}

	/** The world stays visible, because the elements have to fit to what the game itself shows there. */
	@Override
	public void extractBackground(GuiGraphicsExtractor graphics) {
		Canvas canvas = Canvas.of(graphics);
		if (this.minecraft.level == null) {
			this.backdrop.draw(graphics, 0.7f, 0.4f);
		} else {
			canvas.fill(0, 0, this.width, this.height, 0x4D060409);
		}
	}

	@Override
	public boolean isInGameUi() {
		return this.minecraft.level != null;
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		Canvas canvas = Canvas.of(graphics);
		float shown = 1 - this.hidden.to(canvas, this.isMoving);
		// The middle of the screen, while something moves.
		int cross = Palette.fade(0x24FFFFFF, 1 - shown);
		canvas.fill(this.width / 2f, 0, canvas.hairline(), this.height, cross);
		canvas.fill(0, this.height / 2f, this.width, canvas.hairline(), cross);
		if (!Float.isNaN(this.lineX)) {
			canvas.fill(Math.min(this.lineX, this.width - canvas.hairline()), 0, canvas.hairline(), this.height, Palette.PURPLE_LIGHT);
		}
		if (!Float.isNaN(this.lineY)) {
			canvas.fill(0, Math.min(this.lineY, this.height - canvas.hairline()), this.width, canvas.hairline(), Palette.PURPLE_LIGHT);
		}
		canvas.above();
		this.drawElements(canvas);
		canvas.above();
		for (HudItem item : this.layout.items()) {
			Handle handle = this.handles.get(item);
			if (handle != null && item.spot().visible()) {
				handle.extractRenderState(graphics);
			}
		}
		canvas.above();
		// Nothing is in the way while something moves.
		if (shown > 0.01f) {
			float before = canvas.fade(shown * this.entrance.of(canvas, 0));
			if (this.side == Side.NOTHING) {
				this.drawBlock(canvas);
				this.drawTools(canvas);
			} else {
				this.drawSide(canvas);
			}
			canvas.opacity(before);
		}
	}

	private void drawElements(Canvas canvas) {
		HudFrame frame = new HudFrame(canvas, canvas.graphics().deltaTracker().getGameTimeDeltaPartialTick(false), true);
		for (HudItem item : this.layout.items()) {
			Handle handle = this.handles.get(item);
			if (handle == null || !item.spot().visible()) {
				continue;
			}
			HudBox box = item.measure(frame, this.width, this.height);
			if (box == null) {
				handle.follow(item.spot().box(UNKNOWN, this.width, this.height));
			} else {
				handle.follow(box);
				item.draw(frame, box);
			}
		}
	}

	/** The logo and the large buttons in the middle of the screen, or somewhere else if there are elements in the middle. */
	private void drawBlock(Canvas canvas) {
		List<FormattedCharSequence> lines = canvas.wrap(Type.SMALL, this.text(), TEXT);
		float lineHeight = canvas.lineHeight(Type.SMALL);
		int textHeight = Math.round(lines.size() * lineHeight);
		int textWidth = (int) Math.ceil(lines.stream().mapToDouble(line -> canvas.width(Type.SMALL, line)).max().orElse(0));
		if (this.block == null || this.textWidth != textWidth || this.textHeight != textHeight) {
			this.textWidth = textWidth;
			this.textHeight = textHeight;
			this.placeBlock(Math.max(ALL_TILES, textWidth), Tile.HEIGHT + BELOW_TILES + textHeight);
		}
		int center = Math.round(this.blockX.to(canvas, this.block.left() + this.block.width() / 2));
		// The buttons stay at the lower end, with or without the logo above them.
		int tiles = Math.round(this.blockY.to(canvas, this.block.bottom())) - Tile.HEIGHT - BELOW_TILES - textHeight;
		if (!this.isSmall) {
			int top = tiles - TILES;
			// Behind it can be anything, from the night to the snow.
			canvas.glow(center - 70, top + 8, 140, LOGO + 16, 30, 60, 0x4D000000);
			canvas.logo(center, top + LOGO / 2f, LOGO);
			canvas.textCentered(Type.MARK, Texts.of("name"), center, top + LOGO + 12, Palette.WHITE);
		}

		int x = center - ALL_TILES / 2;
		for (Tile tile : this.tiles()) {
			int width = tile == this.mods ? WIDE_TILE : Tile.HEIGHT;
			tile.place(x, tiles, width, Tile.HEIGHT);
			tile.extractRenderState(canvas.graphics());
			x += width + TILE_GAP;
		}

		float middle = tiles + Tile.HEIGHT + BELOW_TILES + lineHeight / 2;
		for (FormattedCharSequence line : lines) {
			float width = canvas.width(Type.SMALL, line);
			canvas.glow(center - width / 2, middle - 1, width, 2, 1, 9, 0x99000000);
			canvas.textCentered(Type.SMALL, line, center, middle, this.isOff() ? Palette.WARNING : Palette.TEXT);
			middle += lineHeight;
		}
	}

	/** @param lower the height of everything but the logo and the name */
	private void placeBlock(int width, int lower) {
		List<HudBox> elements = this.visibleBoxes();
		HudBox whole = Room.find(Room.MIDDLE, width, TILES + lower, this.width, this.height, elements, null);
		this.isSmall = elements.stream().anyMatch(element -> Room.hidden(element, whole) > 0);
		this.block = this.isSmall ? Room.find(Room.MIDDLE, width, lower, this.width, this.height, elements, null) : whole;
		if (!this.glides) {
			this.glides = true;
			this.blockX.set(this.block.left() + this.block.width() / 2);
			this.blockY.set(this.block.bottom());
		}
	}

	private void drawTools(Canvas canvas) {
		List<HexButton> tools = this.tools();
		if (this.corner == null) {
			int width = tools.size() * (HexButton.SIZE + TOOL_GAP) - TOOL_GAP;
			this.corner = Room.find(Room.CORNER, width, HexButton.SIZE, this.width, this.height, this.visibleBoxes(), this.block);
		}
		int x = Math.round(this.corner.left());
		for (HexButton tool : tools) {
			tool.setPosition(x, Math.round(this.corner.top()));
			tool.extractRenderState(canvas.graphics());
			x += HexButton.SIZE + TOOL_GAP;
		}
	}

	private boolean isOff() {
		return !PotentClient.settings().hud && !this.layout.items().isEmpty();
	}

	private Component text() {
		List<HudItem> items = this.layout.items();
		return items.isEmpty() ? Texts.of("hud.empty")
				: this.isOff() ? Texts.of("hud.off")
				: items.stream().noneMatch(item -> item.spot().visible()) ? Texts.of("hud.all_hidden")
				: Texts.of("hud.tips");
	}

	private Component sideName() {
		return this.side == Side.OPTIONS && this.chosen != null ? this.chosen.element().name() : Texts.of("hud.elements");
	}

	/** The narrator also reads what is written on the card. */
	@Override
	public Component getNarrationMessage() {
		return CommonComponents.joinForNarration(this.title, this.side == Side.NOTHING ? this.text() : this.sideName());
	}

	private List<HudBox> visibleBoxes() {
		List<HudBox> boxes = new ArrayList<>();
		for (HudItem item : this.layout.items()) {
			Handle handle = this.handles.get(item);
			if (handle != null && item.spot().visible()) {
				boxes.add(handle.wholeBox());
			}
		}
		return boxes;
	}

	private void drawSide(Canvas canvas) {
		// Only as high as it has to be, because everything below it is hidden.
		int height = Math.min(this.rows.wantedHeight(canvas, this.rows.getWidth()), this.height - 2 * EDGE - HEAD - 1);
		if (this.rows.getHeight() != height) {
			this.placeRows((int) this.card.left(), (int) this.card.width(), height);
		}
		HudBox at = this.card;
		canvas.glow(at.left(), at.top() + 3, at.width(), at.height(), 9, 16, 0x99000000);
		canvas.card(at.left(), at.top(), at.width(), at.height(), 9, 0xF50B0910, Palette.LINE_LIT);
		canvas.text(Type.TITLE, canvas.fit(Type.TITLE, this.sideName(), at.width() - 46), at.left() + 11, at.top() + HEAD / 2f, Palette.WHITE);
		this.back.extractRenderState(canvas.graphics());
		this.rows.extractRenderState(canvas.graphics());
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (super.mouseClicked(event, doubleClick)) {
			return true;
		}
		if (!this.isOnCard(event.x(), event.y())) {
			this.chosen = null;
			this.clearFocus();
			if (this.side == Side.OPTIONS) {
				this.closeSide();
			}
		}
		return true;
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (event.isEscape() && this.side != Side.NOTHING) {
			this.closeSide();
			return true;
		}
		if (OwnKeys.MENU.matches(event)) {
			this.onClose();
			return true;
		}
		if (event.hasControlDownWithQuirk()) {
			if (event.shortcutKey() == KEY_Y || event.shortcutKey() == KEY_Z && event.hasShiftDown()) {
				this.redo();
				return true;
			}
			if (event.shortcutKey() == KEY_Z) {
				this.undo();
				return true;
			}
		}
		return super.keyPressed(event);
	}

	@Override
	public void onClose() {
		this.minecraft.gui.setScreen(this.parent);
	}

	@Override
	public void removed() {
		this.rows.rows().forEach(Row::leave);
		this.layout.save();
	}
}
