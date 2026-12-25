package io.github.dpotentt.potentclient.ui.menu;

import com.mojang.realmsclient.gui.screens.RealmsNotificationsScreen;
import io.github.dpotentt.potentclient.OwnKeys;
import io.github.dpotentt.potentclient.PotentClient;
import io.github.dpotentt.potentclient.game.Accounts;
import io.github.dpotentt.potentclient.game.DiscordAccount;
import io.github.dpotentt.potentclient.game.Friends;
import io.github.dpotentt.potentclient.ui.OwnScreens;
import io.github.dpotentt.potentclient.ui.Places;
import io.github.dpotentt.potentclient.ui.Texts;
import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Entrance;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.draw.Paint;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.draw.Type;
import io.github.dpotentt.potentclient.ui.friends.FriendsScreen;
import io.github.dpotentt.potentclient.ui.hub.Hub;
import io.github.dpotentt.potentclient.ui.widget.HexButton;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.PlayerSkin;
import org.jspecify.annotations.Nullable;

/**
 * The first screen of the game: the player's character on the left, the logo and the ways to play next to it. It still is
 * the game's title screen underneath: that one makes its buttons as always, and this one shows them in its own way.
 */
public final class MainMenu extends TitleScreen {
	private static final int EDGE = 8;
	/** Above the bottom edge, for the small texts. */
	private static final int TEXT_LINE = 12;

	private final Entrance entrance = new Entrance();
	private final Backdrop backdrop = new Backdrop();
	private final Figure figure = new Figure(this.minecraft.getEntityModels());
	private final Accounts accounts = Accounts.get();
	private @Nullable UUID player;
	private @Nullable Supplier<PlayerSkin> skin;
	private @Nullable MiddleButtons middle;
	private @Nullable AbstractButton realms;
	private @Nullable AccountChip chip;
	private @Nullable AccountList list;
	private @Nullable DiscordChip discord;

	@Override
	public void added() {
		super.added();
		OwnScreens.waitForMouse();
		DiscordAccount.get().look();
		this.entrance.restart();
	}

	@Override
	public void init() {
		UUID player = this.minecraft.getUser().getProfileId();
		if (!player.equals(this.player)) {
			this.player = player;
			// What is new in Realms is something else for everybody.
			this.realmsNotificationsScreen = null;
		}
		super.init();
		boolean listWasOpen = this.list != null;
		this.list = null;
		this.middle = new MiddleButtons(this, this::addRenderableWidget, this.entrance);
		this.middle.line("menu.singleplayer", Icon.USER);
		this.middle.line("menu.playdemo", Icon.PLAY);
		this.middle.line("menu.multiplayer", Icon.SERVERS);
		this.realms = this.middle.take("menu.online");
		if (this.realms != null) {
			this.middle.line(this.realms, shortName(this.realms.getMessage()), Icon.PORTAL);
		}
		this.middle.line("menu.resetdemo", Icon.RESTART);
		AbstractButton quit = this.middle.take("menu.quit");
		AbstractButton copyright = this.middle.take("title.credits");
		this.middle.icon(new HexButton(0, 0, Icon.CUBE, Texts.of("page.mods"), input -> this.open(Hub.lastPlace(Hub.Section.MODS))));
		this.middle.icon(new HexButton(0, 0, Icon.CHAT, Texts.of("friends.open"), input -> this.minecraft.gui.setScreen(new FriendsScreen(this)))
				.count(Friends.get()::news));
		this.middle.icon("menu.options", Icon.SLIDERS);
		this.middle.icon("gui.friends.open", Icon.USERS);
		this.middle.icon("options.language", Icon.GLOBE);
		this.middle.icon("options.accessibility", Icon.PERSON);
		this.middle.icon(new HexButton(0, 0, Icon.DISCORD, Texts.of("community.discord"), input -> Places.DISCORD.open(this)));
		this.middle.icon(new HexButton(0, 0, Icon.YOUTUBE, Texts.of("community.youtube"), input -> Places.YOUTUBE.open(this)));
		this.middle.rest();

		// A little to the right, because the character needs room on the left.
		int center = this.width / 2 + Math.clamp(this.width * 6 / 100, 12, 50);
		Link version = new Link(this.version(), this.versionColor(), false, input -> this.open(Hub.Place.CLIENT));
		Link credits = copyright == null ? null : new Link(copyright.getMessage(), Palette.MUTED, true, copyright::onPress);
		int versionWidth = Math.min(version.wantedWidth(), this.width - 2 * EDGE);
		int creditsWidth = credits == null ? 0 : credits.wantedWidth();
		this.middle.place(center, this.height - EDGE, TEXT_LINE + 2, EDGE + versionWidth + 6, this.width - EDGE - creditsWidth - 6);

		this.atTheTop(quit);
		this.atTheBottom(version, credits, versionWidth, creditsWidth);
		if (listWasOpen) {
			this.openAccounts();
		}
	}

	/** Everything here is about Minecraft, and the button also needs room for the icons that say what is new in Realms. */
	private static Component shortName(Component name) {
		return Component.literal(name.getString().replaceFirst("^Minecraft ", ""));
	}

	private void atTheTop(@Nullable AbstractButton quit) {
		this.skin = AccountList.skin(Accounts.current(this.minecraft));
		this.chip = this.addAfterIcons(new AccountChip(this.minecraft.getUser().getName(), this.skin, this.accounts::isSwitching,
				() -> {
					if (this.list == null) {
						this.openAccounts();
					} else {
						this.closeAccounts();
					}
				}));
		this.chip.place(EDGE, EDGE, this.width / 2);
		if (quit != null) {
			this.addAfterIcons(new GameIcon(Icon.CLOSE, quit)).setPosition(this.width - EDGE - HexButton.SIZE, EDGE);
		}
		int right = this.width - EDGE - (quit == null ? 0 : HexButton.SIZE + 6);
		this.discord = this.addAfterIcons(new DiscordChip(right, EDGE, right - this.width / 2 - EDGE - 6));
	}

	private void atTheBottom(Link version, @Nullable Link credits, int versionWidth, int creditsWidth) {
		int y = this.height - EDGE + 2 - TEXT_LINE;
		boolean oneLine = EDGE + versionWidth + 10 + creditsWidth + EDGE <= this.width;
		this.addAfterIcons(version).place(EDGE, y, oneLine ? versionWidth : this.width - 2 * EDGE - creditsWidth - 10, TEXT_LINE);
		if (credits != null) {
			this.addAfterIcons(credits).place(this.width - EDGE - creditsWidth, y, creditsWidth, TEXT_LINE);
		}
	}

	private <T extends AbstractWidget> T addAfterIcons(T widget) {
		widget.setTabOrderGroup(MenuButtons.AFTER_ICONS);
		return this.middle.added(widget);
	}

	@Override
	protected void rebuildWidgets() {
		MenuButtons.rebuild(this, super::rebuildWidgets);
	}

	@Override
	public void tick() {
		super.tick();
		DiscordAccount.get().tick();
		this.discord.follow();
		if (this.accounts.finish(this.minecraft)) {
			DiscordAccount.get().forget();
			this.closeAccounts();
			this.rebuildWidgets();
			this.entrance.restart();
		} else if (this.list != null) {
			this.list.tick();
		} else if (this.accounts.hasProblem()) {
			this.openAccounts();
		}
	}

	private void open(Hub.Place place) {
		this.minecraft.gui.setScreen(new Hub(this, place));
	}

	private void openAccounts() {
		this.list = new AccountList(this, this.accounts, this.chip);
		this.list.widget().setTabOrderGroup(MenuButtons.AFTER_ICONS);
		this.middle.added(this.list.widget());
		this.chip.mark(true);
	}

	private void closeAccounts() {
		if (this.list != null) {
			this.middle.removed(this.list.widget());
			this.removeWidget(this.list.widget());
			this.list = null;
			this.chip.mark(false);
			this.accounts.forget();
		}
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (this.list == null || this.chip.isMouseOver(event.x(), event.y())) {
			return super.mouseClicked(event, doubleClick);
		}
		if (this.list.contains(event.x(), event.y())) {
			// It can cover something, which isn't meant then.
			if (this.list.widget().mouseClicked(event, doubleClick)) {
				this.setFocused(this.list.widget());
				this.setDragging(true);
			}
		} else {
			this.closeAccounts();
		}
		return true;
	}

	@Override
	public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
		return this.list != null ? this.list.widget().mouseScrolled(x, y, scrollX, scrollY) : super.mouseScrolled(x, y, scrollX, scrollY);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (OwnKeys.MENU.matches(event) || OwnKeys.WINDOW.matches(event)) {
			this.open(Hub.lastPlace());
			return true;
		}
		if (this.list != null && event.isEscape()) {
			this.closeAccounts();
			this.setFocused(this.chip);
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		this.backdrop.drawBright(graphics);
		Canvas canvas = Canvas.of(graphics);
		this.middle.prepare(canvas);
		this.drawFigure(canvas);

		float before = canvas.fade(this.entrance.of(canvas, 0));
		this.middle.drawLogo(canvas);
		if (this.splash != null && !this.minecraft.options.hideSplashTexts().get()) {
			// Without the game's yellow.
			this.middle.drawBelowLogo(canvas, Component.literal(this.splash.splash.getString()));
		}
		canvas.opacity(before);

		WideButton realms = this.middle.shown(this.realms);
		if (realms != null) {
			realms.leave(this.realmsNotifications() * 16 + 4);
		}
		if (this.list == null) {
			this.drawWidgets(graphics);
			this.drawRealmsNotifications(graphics, canvas, realms);
		} else {
			graphics.extractWithoutMouse(() -> {
				this.drawWidgets(graphics);
				this.drawRealmsNotifications(graphics, canvas, realms);
			});
			this.chip.extractRenderState(graphics);
			canvas.above();
			this.list.draw(graphics);
		}
	}

	private void drawWidgets(GuiGraphicsExtractor graphics) {
		for (GuiEventListener widget : this.children()) {
			boolean later = this.list != null && (widget == this.list.widget() || widget == this.chip);
			if (widget instanceof Renderable renderable && !later) {
				renderable.extractRenderState(graphics);
			}
		}
	}

	/** It stands on a hexagon, in the middle of the room that the buttons leave. */
	private void drawFigure(Canvas canvas) {
		float room = this.middle.left();
		float height = Math.min(this.height * 0.62f, (room - 2 * EDGE) / Figure.width(1));
		float entered = this.entrance.of(canvas, 0);
		float x = room - Math.clamp(room / 2, Figure.width(height) / 2 + EDGE, Math.max(130, Figure.width(height) / 2 + 24)) - (1 - entered) * 14;
		float floor = Math.min(this.height * 0.86f, this.height - 40);

		float before = canvas.fade(entered);
		canvas.floor(x, floor, height * 0.66f, height * 0.17f, Paint.of(0xB0120D1C), Paint.of(Palette.fade(Palette.PURPLE_LIGHT, 0.8f)));
		canvas.opacity(before);

		// Whatever is about to be used is what it looks at.
		float lookX = canvas.graphics().mouseX();
		float lookY = canvas.graphics().mouseY();
		if (!this.minecraft.getLastInputType().isMouse()) {
			AbstractWidget at = this.getFocused() instanceof AbstractWidget widget ? widget : null;
			lookX = at == null ? this.middle.left() : at.getX() + Math.min(at.getWidth(), 160) / 2f;
			lookY = at == null ? this.height * 0.4f : at.getY() + at.getHeight() / 2f;
		}
		this.figure.draw(canvas, this.skin.get(), x, floor, height, lookX, lookY);
	}

	/** The game draws these small icons at the right end of its own Realms button. */
	private void drawRealmsNotifications(GuiGraphicsExtractor graphics, Canvas canvas, @Nullable WideButton button) {
		if (button == null || this.realmsNotificationsScreen == null) {
			return;
		}
		int right = this.width / 2 + 100;
		int middle = this.height / 4 + 48 + 48 + 10;
		graphics.pose().pushMatrix().translate(button.getRight() - 2 - right,
				canvas.snap(button.getY() + button.getHeight() / 2f - middle));
		this.realmsNotificationsScreen.extractRenderState(graphics);
		graphics.pose().popMatrix();
	}

	/** How many of the icons the game shows. */
	private int realmsNotifications() {
		if (this.realmsNotificationsScreen == null) {
			return 0;
		}
		int icons = RealmsNotificationsScreen.hasUnseenNotifications ? 1 : 0;
		if (this.minecraft.options.realmsNotifications().get()) {
			icons += RealmsNotificationsScreen.hasUnreadNews ? 1 : 0;
			icons += RealmsNotificationsScreen.trialAvailable ? 1 : 0;
			icons += this.realmsNotificationsScreen.numberOfPendingInvites != 0 ? 1 : 0;
		}
		return icons;
	}

	/** Like on the game's own title screen, which also says whether something about the game was changed. */
	private Component version() {
		// Without the version of Minecraft that the mod's own version ends with.
		String own = PotentClient.link().modVersion().replaceFirst("\\+.*", "");
		String text = "Potent Client " + own + "  ·  Minecraft " + SharedConstants.getCurrentVersion().name();
		if (this.minecraft.isDemo()) {
			text += " Demo";
		}
		if (Minecraft.checkModStatus().shouldReportAsModified()) {
			text += Language.getInstance().getOrDefault("menu.modded");
		}
		return Component.literal(text);
	}

	/** If the launcher and the mod don't belong together, the page about the versions says what to do. */
	private int versionColor() {
		return switch (PotentClient.link().state()) {
			case ALONE, MATCHED -> Palette.MUTED;
			case UNREADABLE, OTHER_VERSION -> Palette.WARNING;
		};
	}
}
