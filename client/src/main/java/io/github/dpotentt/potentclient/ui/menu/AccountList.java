package io.github.dpotentt.potentclient.ui.menu;

import com.mojang.util.UndashedUuid;
import io.github.dpotentt.potentclient.game.Accounts;
import io.github.dpotentt.potentclient.link.AccountLine.Player;
import io.github.dpotentt.potentclient.ui.Texts;
import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.draw.Motion;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.widget.ActionRow;
import io.github.dpotentt.potentclient.ui.widget.Row;
import io.github.dpotentt.potentclient.ui.widget.ScrollList;
import io.github.dpotentt.potentclient.ui.widget.TextRow;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
//? if >=26.4
import net.minecraft.client.gui.screens.reporting.DiscardReportWarningScreen;
import net.minecraft.client.multiplayer.chat.report.Report;
//? end
import net.minecraft.client.multiplayer.chat.report.ReportingContext;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.PlayerSkin;
import net.minecraft.world.item.component.ResolvableProfile;
import org.jspecify.annotations.Nullable;

/** The list that the {@link AccountChip} opens. It follows what happens in the launcher while it is open. */
final class AccountList {
	private static final int WIDTH = 160;
	private static final int PADDING = 3;
	/** Ticks from one look at the launcher to the next. */
	private static final int LOOK_EVERY = 40;

	private final Minecraft game;
	private final MainMenu menu;
	private final Accounts accounts;
	private final ScrollList list = new ScrollList(Texts.of("accounts"), false);
	private final Motion shown = new Motion(0, 0.05f);
	private final int x;
	private final int y;
	private final int width;
	private final int highest;
	private Accounts.@Nullable View view;
	private int height;
	private int ticks;

	/** @param below the chip that belongs to it */
	AccountList(MainMenu menu, Accounts accounts, AccountChip below) {
		this.game = Minecraft.getInstance();
		this.menu = menu;
		this.accounts = accounts;
		this.x = below.getX();
		this.y = below.getBottom() + 4;
		this.width = Math.max(WIDTH, below.getWidth());
		this.highest = menu.height - this.y - 8;
		accounts.refresh();
		this.update();
	}

	ScrollList widget() {
		return this.list;
	}

	boolean contains(double x, double y) {
		return x >= this.x && x < this.x + this.width && y >= this.y && y < this.y + this.height;
	}

	void tick() {
		if (++this.ticks % LOOK_EVERY == 0) {
			this.accounts.refresh();
		}
		this.update();
	}

	private void update() {
		Accounts.View now = this.accounts.view(this.game);
		if (now.equals(this.view)) {
			return;
		}
		this.view = now;
		this.list.update(this.rows(now));
	}

	private List<Row> rows(Accounts.View view) {
		List<Row> rows = new ArrayList<>();
		boolean open = view.state() == Accounts.State.OPEN;
		rows.add(new AccountRow(this.game.getUser().getName(), skin(Accounts.current(this.game)), AccountRow.State.ACTIVE, false, () -> { }));
		if (open) {
			for (Player player : view.players()) {
				if (!player.id().equals(view.active())) {
					rows.add(this.row(player, view));
				}
			}
			ActionRow add = new ActionRow(Texts.of("accounts.add"), Icon.PLUS, input -> this.accounts.signIn());
			// It would cover the words below the row.
			add.hint(view.message() == null ? Texts.of("accounts.add.hint") : null);
			add.active = view.next() == null;
			rows.add(add);
		}
		Component words = switch (view.state()) {
			case DEMO -> Texts.of("accounts.demo");
			case ALONE -> Texts.of("accounts.alone");
			case CLOSED -> Texts.of("accounts.closed");
			case OPEN -> view.message();
		};
		if (words != null) {
			rows.add(new TextRow(words, !open ? 0 : view.problem() ? Palette.WARNING : Palette.PURPLE_LIGHT));
		}
		return rows;
	}

	private AccountRow row(Player player, Accounts.View view) {
		AccountRow.State state = AccountRow.State.OTHER;
		if (player.id().equals(view.next())) {
			state = AccountRow.State.NEXT;
		} else if (player.needsSignIn()) {
			state = AccountRow.State.SIGN_IN_AGAIN;
		}
		Runnable action = player.needsSignIn() ? this.accounts::signIn : () -> this.switchTo(player);
		UUID id = UndashedUuid.fromStringLenient(player.id());
		return new AccountRow(player.name(), skin(ResolvableProfile.createUnresolved(id)), state, view.next() == null, action);
	}

	/** A report about somebody that isn't sent yet belongs to the account that wrote it, so this asks first. */
	private void switchTo(Player player) {
		ReportingContext reports = this.game.getReportingContext();
		if (!reports.hasDraftReport()) {
			this.accounts.switchTo(player);
			return;
		}
		this.accounts.forget();
		//? if >=26.4
		Report draft = reports.getDraftReport().copy();
		this.game.gui.setScreen(new DiscardReportWarningScreen(this.menu, Component.translatable("gui.abuseReport.draft.quittotitle.title.new"),
				Texts.of("accounts.report"), buttons -> {
					buttons.addButton(Component.translatable("gui.abuseReport.draft.edit"), true,
							button -> this.game.gui.setScreen(draft.createScreen(this.menu, reports)));
					buttons.addButton(Texts.of("accounts.report.discard"), false, button -> {
						reports.setReportDraft(null);
						this.accounts.switchTo(player);
						this.game.gui.setScreen(this.menu);
					});
				}));
		//? else
		//- reports.draftReportHandled(this.game, this.menu, () -> {
		//- 	this.accounts.switchTo(player);
		//- 	this.game.gui.setScreen(this.menu);
		//- }, true);
		//? end
	}

	/** The game asks for a skin in the background, and has one of its own until then. */
	static Supplier<PlayerSkin> skin(ResolvableProfile profile) {
		return () -> Minecraft.getInstance().playerSkinRenderCache().getOrDefault(profile).playerSkin();
	}

	void draw(GuiGraphicsExtractor graphics) {
		Canvas canvas = Canvas.of(graphics);
		// The rows go from side to side, unless there are so many that the bar next to them needs room.
		int inside = this.width - 2 * PADDING + ScrollList.BAR_ROOM;
		int rows = this.list.wantedHeight(canvas, inside);
		int height = rows - ScrollList.END + 2 * PADDING;
		if (height > this.highest) {
			height = this.highest;
			inside = this.width - PADDING;
			rows = height - 2 * PADDING;
		}
		if (height != this.height) {
			this.height = height;
			this.list.place(this.x + PADDING, this.y + PADDING, inside, rows);
		}

		float shown = this.shown.to(canvas, 1);
		float before = canvas.fade(shown);
		canvas.move(0, (shown - 1) * 6);
		canvas.glow(this.x, this.y + 3, this.width, this.height, 7, 14, 0x90000000);
		canvas.card(this.x, this.y, this.width, this.height, 7, 0xF20F0D16, Palette.LINE_LIT);
		this.list.extractRenderState(graphics);
		canvas.moveBack();
		canvas.opacity(before);
	}
}
