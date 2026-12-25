package io.github.dpotentt.potentclient.ui.hub;

import io.github.dpotentt.potentclient.game.DiscordAccount;
import io.github.dpotentt.potentclient.ui.Places;
import io.github.dpotentt.potentclient.ui.Texts;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.widget.ActionRow;
import io.github.dpotentt.potentclient.ui.widget.Heading;
import io.github.dpotentt.potentclient.ui.widget.Row;
import io.github.dpotentt.potentclient.ui.widget.TextRow;
import java.util.List;
import net.minecraft.network.chat.Component;

/** The ways to our Discord server and our YouTube channel, and the player's own account on Discord. */
final class CommunityPage extends Page {
	private final Hub hub;
	private final DiscordAccount account = DiscordAccount.get();
	private int shown;

	CommunityPage(Hub hub) {
		super(Icon.DISCORD, Texts.of("page.community"));
		this.hub = hub;
	}

	@Override
	protected void fill(List<Row> rows) {
		this.shown = this.account.changes();
		rows.add(new ActionRow(Texts.of("community.discord"), Icon.LINK, input -> Places.DISCORD.open(this.hub)));
		rows.add(new ActionRow(Texts.of("community.youtube"), Icon.LINK, input -> Places.YOUTUBE.open(this.hub)));

		rows.add(new Heading(Texts.of("discord.title")));
		if (!this.account.isThere()) {
			rows.add(new TextRow(Texts.of("discord.alone"), Palette.FAINT));
		} else if (this.account.state() == DiscordAccount.State.CONNECTED) {
			rows.add(new TextRow(Texts.of("discord.connected"), Palette.PURPLE));
			rows.add(new ActionRow(Texts.of("discord.disconnect"), Icon.CLOSE, input -> this.account.disconnect()));
		} else if (this.account.state() == DiscordAccount.State.WAITING) {
			rows.add(new TextRow(Texts.of("discord.authorise"), Palette.PURPLE));
			rows.add(new ActionRow(Texts.of("discord.again"), Icon.LINK, input -> this.account.connect()));
		} else {
			rows.add(new TextRow(Texts.of("discord.why"), 0));
			rows.add(new ActionRow(Texts.of("discord.link"), Icon.DISCORD, input -> this.account.connect()));
		}
		Component problem = this.account.problem();
		if (problem != null) {
			rows.add(new TextRow(problem, Palette.WARNING));
		}
	}

	@Override
	void comeBack() {
		this.account.look();
	}

	@Override
	void tick() {
		if (this.hub.shows(this)) {
			this.account.tick();
		}
		if (this.shown != this.account.changes()) {
			this.hub.fillAgain(this);
		}
	}
}
