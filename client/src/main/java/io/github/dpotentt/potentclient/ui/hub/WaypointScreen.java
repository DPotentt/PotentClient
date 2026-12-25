package io.github.dpotentt.potentclient.ui.hub;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.dpotentt.potentclient.feature.Features;
import io.github.dpotentt.potentclient.features.Say;
import io.github.dpotentt.potentclient.features.Waypoint;
import io.github.dpotentt.potentclient.features.Waypoints;
import io.github.dpotentt.potentclient.ui.OwnScreens;
import io.github.dpotentt.potentclient.ui.Texts;
import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Entrance;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.draw.Type;
import io.github.dpotentt.potentclient.ui.widget.Row;
import io.github.dpotentt.potentclient.ui.widget.ScrollList;
import io.github.dpotentt.potentclient.ui.widget.TextButton;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.CommonComponents;

/** Asks what a new waypoint should be called. The name can be typed at once, and the Enter key is all that is needed after it. */
public final class WaypointScreen extends Screen {
	private static final int WIDTH = 230;
	private static final int HEAD = 28;
	private static final int FOOT = 32;
	private static final int EDGE = 8;

	private final Waypoint place;
	private final List<Row> rows = new ArrayList<>();
	private final ScrollList list = new ScrollList(CommonComponents.EMPTY);
	private final TextButton cancel = new TextButton(CommonComponents.GUI_CANCEL, false, input -> this.onClose());
	private final TextButton add = new TextButton(Texts.of("waypoints.save"), true, input -> this.save());
	private final Entrance entrance = new Entrance();
	private ScreenRectangle window = ScreenRectangle.empty();
	private int rowsHeight;

	/** @param place where the player was when they wanted it; nobody else knows it yet */
	public WaypointScreen(Waypoint place) {
		super(Texts.of("waypoints.new"));
		this.place = place;
		WaypointRows.addFields(this.rows, place, Features.WAYPOINTS.nextName(), () -> {
		});
	}

	@Override
	public void added() {
		super.added();
		OwnScreens.waitForMouse();
		this.entrance.restart();
	}

	@Override
	public void init() {
		GuiEventListener before = this.list.getFocused();
		this.list.update(this.rows);
		this.arrange();
		this.addRenderableWidget(this.list);
		this.addRenderableWidget(this.cancel);
		this.addRenderableWidget(this.add);
		this.setFocused(this.list);
		this.list.setFocused(before == null ? this.rows.getFirst() : before);
	}

	private int height(List<Row> rows) {
		return rows.stream().mapToInt(Row::getHeight).sum();
	}

	/** The window grows when somebody opens the colours, as far as there is room. */
	private void arrange() {
		this.rowsHeight = this.height(this.rows);
		int width = Math.min(WIDTH, this.width - 8);
		int height = Math.min(HEAD + this.rowsHeight + ScrollList.END + FOOT, this.height - 8);
		int left = (this.width - width) / 2;
		int top = (this.height - height) / 2;
		this.window = new ScreenRectangle(left, top, width, height);
		this.list.place(left + EDGE, top + HEAD, width - 2 * EDGE + ScrollList.BAR_ROOM, height - HEAD - FOOT);
		int button = (width - 2 * EDGE - 6) / 2;
		int y = top + height - EDGE - TextButton.HEIGHT;
		this.cancel.place(left + EDGE, y, button, TextButton.HEIGHT);
		this.add.place(left + width - EDGE - button, y, button, TextButton.HEIGHT);
	}

	private void save() {
		if (Features.WAYPOINTS.put(this.place)) {
			Say.above(Texts.of("say.waypoint", this.place.name));
		}
		this.onClose();
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		boolean enter = event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER;
		if (enter && this.getFocused() == this.list) {
			this.save();
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	public void tick() {
		this.list.tick();
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics) {
		Canvas.of(graphics).fill(0, 0, this.width, this.height, 0x40060409);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		if (this.rowsHeight != this.height(this.rows)) {
			this.arrange();
		}
		Canvas canvas = Canvas.of(graphics);
		float in = this.entrance.of(canvas, 0);
		float before = canvas.fade(in);
		canvas.move(0, (1 - in) * 8);
		int left = this.window.left();
		int top = this.window.top();
		canvas.glow(left, top + 5, this.window.width(), this.window.height(), 10, 20, 0x99000000);
		canvas.card(left, top, this.window.width(), this.window.height(), 10, 0xE60B0910, Palette.LINE_LIT);
		String letters = this.place.letters();
		Waypoints.drawSign(canvas, letters.isEmpty() ? Waypoint.initials(Features.WAYPOINTS.nextName()) : letters, this.place.color, left + EDGE + 9, top + HEAD / 2f);
		canvas.text(Type.TITLE, this.title, left + EDGE + 23, top + HEAD / 2f, Palette.WHITE);
		for (GuiEventListener widget : this.children()) {
			if (widget instanceof Renderable renderable) {
				renderable.extractRenderState(graphics);
			}
		}
		canvas.moveBack();
		canvas.opacity(before);
	}
}
