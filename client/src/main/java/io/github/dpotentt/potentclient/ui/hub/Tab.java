package io.github.dpotentt.potentclient.ui.hub;

import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Motion;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.draw.Type;
import io.github.dpotentt.potentclient.ui.widget.Control;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/** The name of a page in the list on the left. */
final class Tab extends Control {
	/** Without room for the names there are only icons. */
	static final int ICON_ONLY = 24;
	private static final int TEXT = 23;
	private static final int END = 7;

	private final Page page;
	private final Runnable open;
	private final Motion chosen = new Motion(0, 0.05f);
	private boolean isChosen;
	private boolean shortened;

	Tab(Page page, Runnable open) {
		super(0, 0, 0, 0, page.name());
		this.page = page;
		this.open = open;
	}

	/** How wide it has to be to show the whole name. */
	int wantedWidth() {
		return TEXT + END + (int) Math.ceil(Canvas.measure(Type.BODY, this.getMessage()));
	}

	void choose(boolean chosen) {
		this.isChosen = chosen;
	}

	@Override
	protected void press(InputWithModifiers input) {
		this.open.run();
	}

	@Override
	public @Nullable Component hint() {
		return this.shortened ? this.getMessage() : null;
	}

	@Override
	protected void draw(Canvas canvas, float lit) {
		float on = this.chosen.to(canvas, this.isChosen);
		float x = this.getX();
		float y = this.getY();
		float width = this.getWidth();
		float height = this.getHeight();
		float middle = y + height / 2;
		canvas.box(x, y, width, height, 4, Palette.fade(0x17FFFFFF, lit));
		canvas.box(x, y, width, height, 4, Palette.fade(0x3DA855F7, on));
		int color = Palette.mix(Palette.mix(Palette.MUTED, Palette.TEXT, lit), Palette.WHITE, on);
		if (width <= ICON_ONLY) {
			canvas.icon(this.page.icon(), x + width / 2, middle, Math.min(11, height - 1), color);
			this.shortened = true;
			return;
		}
		canvas.icon(this.page.icon(), x + 12, middle, 10, color);
		float room = width - TEXT - END + 1;
		this.shortened = canvas.width(Type.BODY, this.getMessage()) > room;
		canvas.text(Type.BODY, canvas.fit(Type.BODY, this.getMessage(), room), x + TEXT, middle, color);
	}
}
