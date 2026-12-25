package io.github.dpotentt.potentclient.features;

import io.github.dpotentt.potentclient.PotentClient;
import io.github.dpotentt.potentclient.feature.Feature;
import io.github.dpotentt.potentclient.feature.Option;
import io.github.dpotentt.potentclient.feature.Options;
import io.github.dpotentt.potentclient.link.Bottles;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.jspecify.annotations.Nullable;

/**
 * The names above players, with a small flask for everybody who plays with Potent Client.
 *
 * <p>There is no server of our own that would know who does. Instead, it is said where the game says which parts of the
 * skin a player shows: a server passes that number on to everybody nearby, and the game uses only seven of its eight bits.
 *
 * <p>The flask is empty, except for those who have Potent+ (see {@link Bottles}).
 */
public final class NameTags extends Feature {
	private static final int MARK = 0x80;

	/** The empty one, and then those with a colour. */
	private static final Component[] FLASKS = new Component[9];

	static {
		for (int i = 0; i < FLASKS.length; i++) {
			FLASKS[i] = flask((char) ('\uE000' + i));
		}
	}

	/** The flask is a letter of a font of its own (see OwnPack), so it can be in every text. */
	private static Component flask(char letter) {
		return Component.literal(String.valueOf(letter)).withStyle(style -> style.withFont(new FontDescription.Resource(PotentClient.id("icons"))).withColor(0xFFFFFF).withShadowColor(0).withItalic(false));
	}

	private final Option.Switch own = this.options.onOff("name_own", true);
	private final Option.Switch flask = this.options.onOff("name_flask", true);
	private final Option.Switch inList = this.options.onOff("name_list", true);
	private final Option.Switch tell = this.options.onOff("name_tell", true);
	private final Option.Range background = this.options.number("name_background", 0.25f, 0, 1, 0.05f, Options::percent);

	private final Set<UUID> known = new HashSet<>();
	private @Nullable Object server;
	private boolean told;

	public NameTags() {
		super("name_tags", Group.SCREEN, Icon.TAG, true);
	}

	/** @param parts of the skin that the player shows @return what the server is told */
	public int tell(int parts) {
		this.told = this.isOn() && this.tell.on();
		return this.told ? parts | MARK : parts;
	}

	@Override
	public void changed() {
		Minecraft game = Minecraft.getInstance();
		if (game != null && game.player != null && this.told != (this.isOn() && this.tell.on())) {
			game.options.broadcastOptions();
		}
	}

	/** Remembers who has the mark, because the list also has those who are far away. */
	@Override
	protected void tick(Minecraft game) {
		if (this.server != game.getConnection()) {
			this.server = game.getConnection();
			this.known.clear();
		}
		if (game.player.tickCount % 20 == 0) {
			for (Player player : game.level.players()) {
				if (hasMark(player)) {
					this.known.add(player.getUUID());
				} else {
					this.known.remove(player.getUUID());
				}
			}
		}
	}

	private static boolean hasMark(Player player) {
		return (player.getEntityData().get(Player.DATA_PLAYER_MODE_CUSTOMISATION) & MARK) != 0;
	}

	/** @param name above somebody's head */
	public Component above(Entity entity, Component name) {
		return this.flask.on() && entity instanceof Player player && (player == Minecraft.getInstance().player || hasMark(player)) ? withFlask(player.getUUID(), name) : name;
	}

	public Component inList(UUID player, Component name) {
		Player self = Minecraft.getInstance().player;
		boolean plays = this.known.contains(player) || self != null && player.equals(self.getUUID());
		return this.flask.on() && this.inList.on() && plays ? withFlask(player, name) : name;
	}

	private static Component withFlask(UUID player, Component name) {
		return Component.empty().append(FLASKS[Math.min(PotentClient.link().bottles().of(player), FLASKS.length - 1)]).append(" ").append(name);
	}

	/** The game never shows the player their own name. */
	public boolean showsOwn() {
		return this.own.on() && !Minecraft.getInstance().options.getCameraType().isFirstPerson();
	}

	public float background() {
		return this.background.get();
	}
}
