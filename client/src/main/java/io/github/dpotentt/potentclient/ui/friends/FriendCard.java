package io.github.dpotentt.potentclient.ui.friends;

import io.github.dpotentt.potentclient.game.Friends;
import io.github.dpotentt.potentclient.link.FriendList.Friend;
import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.draw.Type;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.gui.components.toasts.ToastManager;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.PlayerSkin;

/** Says for a few seconds that a friend has written something. It is one of the game's own messages at the upper right. */
public final class FriendCard implements Toast {
	private static final long SHOWN = 6_000;
	private static final int HEAD = 16;
	private static final int EDGE = 3;

	private final String id;
	private final Component name;
	private final Supplier<PlayerSkin> skin;
	private Component text;
	private boolean changed;
	private long since;
	private Visibility wanted = Visibility.SHOW;

	private FriendCard(Friend friend, Component text) {
		this.id = friend.id();
		this.name = Component.literal(friend.name());
		this.skin = Friends.skin(friend.id());
		this.text = text;
	}

	/** Somebody who writes several times quickly only has one card. */
	public static void show(Minecraft game, Friend friend, Component text) {
		ToastManager all = game.gui.toastManager();
		FriendCard card = all.getToast(FriendCard.class, friend.id());
		if (card == null) {
			all.addToast(new FriendCard(friend, text));
		} else {
			card.text = text;
			card.changed = true;
		}
	}

	@Override
	public Object getToken() {
		return this.id;
	}

	@Override
	public Visibility getWantedVisibility() {
		return this.wanted;
	}

	@Override
	public void update(ToastManager manager, long visibleFor) {
		if (this.changed) {
			this.changed = false;
			this.since = visibleFor;
		}
		boolean isRead = Minecraft.getInstance().gui.screen() instanceof FriendsScreen;
		this.wanted = !isRead && visibleFor - this.since < SHOWN * manager.getNotificationDisplayTimeMultiplier() ? Visibility.SHOW : Visibility.HIDE;
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, Font font, long visibleFor) {
		Canvas canvas = Canvas.of(graphics);
		float right = this.width() - EDGE;
		float middle = this.height() / 2f;
		canvas.card(EDGE, EDGE, right - EDGE, this.height() - 2 * EDGE, 6, 0xF20F0D16, Palette.LINE_LIT);
		canvas.face(this.skin.get(), EDGE + 6, middle - HEAD / 2f, HEAD);
		float x = EDGE + 6 + HEAD + 7;
		canvas.icon(Icon.CHAT, right - 10, middle - 5, 9, Palette.PURPLE_LIGHT);
		canvas.text(Type.STRONG, canvas.fit(Type.STRONG, this.name, right - 18 - x), x, middle - 5, Palette.WHITE);
		canvas.text(Type.BODY, canvas.fit(Type.BODY, this.text, right - 6 - x), x, middle + 5.5f, Palette.MUTED);
	}
}
