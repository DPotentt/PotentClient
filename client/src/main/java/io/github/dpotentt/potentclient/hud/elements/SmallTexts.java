package io.github.dpotentt.potentclient.hud.elements;

import io.github.dpotentt.potentclient.feature.Features;
import io.github.dpotentt.potentclient.feature.Option;
import io.github.dpotentt.potentclient.hud.Anchor;
import io.github.dpotentt.potentclient.hud.Spot;
import io.github.dpotentt.potentclient.ui.Texts;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/** The elements that need no more than a few lines of code each. */
final class SmallTexts {
	private SmallTexts() {
	}

	/** @param seconds how long something took */
	static String duration(long seconds) {
		long hours = seconds / 3600;
		return hours > 0
				? String.format(Locale.ROOT, "%d:%02d:%02d", hours, seconds / 60 % 60, seconds % 60)
				: String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
	}

	static final class ViewAngles extends TextElement {
		ViewAngles() {
			super("view_angles", Icon.EYE, Spot.at(Anchor.TOP_LEFT, 4, 140).shown(false), 50);
			this.withLook(true);
		}

		@Override
		protected void write(boolean example) {
			this.line("yaw", angle(example ? 90 : Mth.wrapDegrees(this.game.player.getYRot())));
			this.line("pitch", angle(example ? -12.5f : this.game.player.getXRot()));
		}

		private static String angle(float degrees) {
			return String.format(Locale.ROOT, "%.1f°", degrees);
		}
	}

	static final class Clock extends TextElement {
		private final Option.Switch wholeDay = this.options.onOff("whole_day", true);
		private final Option.Switch seconds = this.options.onOff("seconds", false);
		private final Option.Switch date = this.options.onOff("date", false);

		Clock() {
			super("clock", Icon.CLOCK, Spot.at(Anchor.TOP_RIGHT, -4, 4).shown(false), 250);
			this.withLook(true);
		}

		@Override
		protected void write(boolean example) {
			LocalDateTime now = LocalDateTime.now();
			String second = this.seconds.on() ? ":ss" : "";
			this.line("time", now.format(DateTimeFormatter.ofPattern(this.wholeDay.on() ? "HH:mm" + second : "h:mm" + second + " a", Locale.ENGLISH)));
			if (this.date.on()) {
				this.line("date", now.format(DateTimeFormatter.ISO_LOCAL_DATE));
			}
		}
	}

	static final class WorldTime extends TextElement {
		private static final int DAY = 24000;
		private final Option.Switch time = this.options.onOff("world_clock", true);

		WorldTime() {
			super("day_counter", Icon.CALENDAR, Spot.at(Anchor.TOP_RIGHT, -4, 24).shown(false), 250);
			this.withLook(true);
		}

		@Override
		protected void write(boolean example) {
			long ticks = example ? 7 * DAY + 3500 : Features.SKY_TIME.real(() -> this.game.level.getOverworldClockTime());
			this.line("day", Long.toString(ticks / DAY));
			if (this.time.on()) {
				// A day of the game begins at six o'clock in the morning.
				long minutes = (ticks % DAY * 60 / 1000 + 6 * 60) % (24 * 60);
				this.line("world_time", String.format(Locale.ROOT, "%02d:%02d", minutes / 60, minutes % 60));
			}
		}
	}

	static final class PlayTime extends TextElement {
		private @Nullable Object world;
		private long since;

		PlayTime() {
			super("play_time", Icon.HOURGLASS, Spot.at(Anchor.TOP_RIGHT, -4, 58).shown(false), 250);
			this.withLook(true);
		}

		@Override
		protected void write(boolean example) {
			if (!example && this.world != this.game.player.connection) {
				this.world = this.game.player.connection;
				this.since = Util.getMillis();
			}
			this.line("played", duration(example ? 754 : (Util.getMillis() - this.since) / 1000));
		}
	}

	static final class Memory extends TextElement {
		private final Option.Switch percent = this.options.onOff("percent", false);

		Memory() {
			super("memory", Icon.CHIP, Spot.at(Anchor.TOP_RIGHT, -4, 78).shown(false), 500);
			this.withLook(true);
		}

		@Override
		protected void write(boolean example) {
			Runtime java = Runtime.getRuntime();
			long used = java.totalMemory() - java.freeMemory();
			this.line("memory", this.percent.on()
					? used * 100 / java.maxMemory() + "%"
					: (used >> 20) + " / " + (java.maxMemory() >> 20) + " MB");
		}
	}

	static final class Speed extends TextElement {
		enum Unit {
			BLOCKS, KILOMETRES
		}

		private final Option.Choice<Unit> unit = this.options.choice("speed_unit", Unit.BLOCKS);
		private final Option.Switch upwards = this.options.onOff("upwards", false);
		private double speed;

		Speed() {
			super("speed", Icon.GAUGE, Spot.at(Anchor.TOP_LEFT, 4, 170).shown(false), 100);
			this.withLook(true);
		}

		@Override
		void tick() {
			// What is ridden moves the player as well.
			Entity player = this.game.player;
			Vec3 moved = new Vec3(player.getX() - player.xo, this.upwards.on() ? player.getY() - player.yo : 0, player.getZ() - player.zo);
			this.speed = this.speed * 0.6 + moved.length() * 20 * 0.4;
		}

		@Override
		protected void write(boolean example) {
			double now = example ? 5.61 : this.speed < 0.005 ? 0 : this.speed;
			this.line("speed", this.unit.get() == Unit.BLOCKS
					? String.format(Locale.ROOT, "%.2f m/s", now)
					: String.format(Locale.ROOT, "%.1f km/h", now * 3.6));
		}
	}

	static final class ServerAddress extends TextElement {
		ServerAddress() {
			super("server_address", Icon.SERVERS, Spot.at(Anchor.TOP, 0, 4).shown(false), 1000);
			this.withLook(false);
		}

		@Override
		protected void write(boolean example) {
			ServerData server = this.game.getCurrentServer();
			this.line(example ? Component.literal("play.example.com")
					: server == null ? Component.translatable("menu.singleplayer") : Component.literal(server.ip));
		}
	}

	static final class Light extends TextElement {
		private final Option.Switch sky = this.options.onOff("sky_light", true);
		private final Option.Switch colored = this.options.onOff("spawn_colored", true);

		Light() {
			super("light", Icon.SUN, Spot.at(Anchor.TOP_LEFT, 4, 190).shown(false), 100);
			this.withLook(true);
		}

		@Override
		protected void write(boolean example) {
			BlockPos at = example ? BlockPos.ZERO : this.game.player.blockPosition();
			int block = example ? 9 : this.game.level.getBrightness(LightLayer.BLOCK, at);
			// Monsters only appear where there is no light from blocks.
			this.line("block_light", Component.literal(Integer.toString(block)), this.colored.on() ? block == 0 ? Colors.BAD : Colors.GOOD : 0);
			if (this.sky.on()) {
				this.line("sky_light", Integer.toString(example ? 15 : this.game.level.getBrightness(LightLayer.SKY, at)));
			}
		}
	}

	static final class HeightLimit extends TextElement {
		HeightLimit() {
			super("height_limit", Icon.RULER, Spot.at(Anchor.TOP_LEFT, 4, 220).shown(false), 100);
			this.withLook(true);
		}

		@Override
		protected void write(boolean example) {
			// The highest block that can be placed.
			int highest = example ? 319 : this.game.level.getMaxY();
			int left = example ? 255 : highest - this.game.player.blockPosition().getY();
			this.line("height_limit", Component.literal(Integer.toString(left)), left <= 5 ? Colors.BAD : left <= 15 ? Colors.FAIR : 0);
		}
	}

	/** What the feet do, and why. */
	static final class Movement extends TextElement {
		Movement() {
			super("movement", Icon.RUN, Spot.at(Anchor.BOTTOM_LEFT, 4, -4).shown(false), 50);
			this.withLook(false);
		}

		@Override
		protected void write(boolean example) {
			if (example) {
				this.line(Texts.of("movement.sprinting"));
				return;
			}
			var player = this.game.player;
			if (player.getAbilities().flying) {
				this.line(Texts.of("movement.flying"));
			} else if (player.isFallFlying()) {
				this.line(Texts.of("movement.gliding"));
			}
			if (player.isSwimming()) {
				this.line(Texts.of("movement.swimming"));
			} else if (player.isSprinting()) {
				this.line(Texts.of("movement.sprinting"));
			}
			if (player.isShiftKeyDown()) {
				this.line(Texts.of("movement.sneaking"));
			}
		}
	}
}
