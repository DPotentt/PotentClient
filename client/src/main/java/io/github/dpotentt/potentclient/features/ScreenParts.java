package io.github.dpotentt.potentclient.features;

import io.github.dpotentt.potentclient.feature.Feature;
import io.github.dpotentt.potentclient.feature.Option;
import io.github.dpotentt.potentclient.feature.Options;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Parts of the screen that the game draws itself, in another size, in other colours or not at all. */
public final class ScreenParts {
	private ScreenParts() {
	}

	/** Lets something be drawn larger or smaller around a point. */
	private static void scaled(GuiGraphicsExtractor graphics, float x, float y, float moveX, float moveY, float scale, Runnable draw) {
		graphics.pose().pushMatrix().translate(x + moveX, y + moveY).scale(scale).translate(-x, -y);
		draw.run();
		graphics.pose().popMatrix();
	}

	public static final class Scoreboard extends Feature {
		private final Option.Switch hidden = this.options.onOff("scoreboard_hidden", false);
		private final Option.Switch numbers = this.options.onOff("scoreboard_numbers", false);
		private final Option.Range size = this.options.number("size", 1, 0.5f, 2, 0.05f, Options::percent);
		private final Option.Range upwards = this.options.number("offset_y", 0, -150, 150, 5, Options::whole);
		private final Option.Switch background = this.options.onOff("background", true);
		private final Option.Color color = this.options.color("background_color", 0x66000000);
		private final Option.Color title = this.options.color("title_color", 0x80000000);

		public Scoreboard() {
			super("scoreboard", Group.SCREEN, Icon.TEXT, false);
		}

		public boolean hasNumbers() {
			return this.numbers.on();
		}

		public int background(boolean title) {
			return !this.background.on() ? 0 : title ? this.title.now() : this.color.now();
		}

		public void draw(GuiGraphicsExtractor graphics, Runnable draw) {
			if (!this.hidden.on()) {
				scaled(graphics, graphics.guiWidth(), graphics.guiHeight() / 2f, 0, this.upwards.get(), this.size.get(), draw);
			}
		}
	}

	public static final class BossBars extends Feature {
		private final Option.Switch hidden = this.options.onOff("boss_bars_hidden", false);
		private final Option.Range size = this.options.number("size", 0.75f, 0.4f, 2, 0.05f, Options::percent);
		private final Option.Range down = this.options.number("offset_y", 0, 0, 200, 5, Options::whole);

		public BossBars() {
			super("boss_bars", Group.SCREEN, Icon.BARS, false);
		}

		public void draw(GuiGraphicsExtractor graphics, Runnable draw) {
			if (!this.hidden.on()) {
				scaled(graphics, graphics.guiWidth() / 2f, 0, 0, this.down.get(), this.size.get(), draw);
			}
		}
	}

	public static final class Titles extends Feature {
		private final Option.Switch titles = this.options.onOff("titles_shown", true);
		private final Option.Range size = this.options.number("size", 0.6f, 0.2f, 1.5f, 0.05f, Options::percent);
		private final Option.Range down = this.options.number("offset_y", 0, -100, 100, 5, Options::whole);
		private final Option.Switch messages = this.options.onOff("action_bar", true);
		private final Option.Range messageSize = this.options.number("action_bar_size", 1, 0.5f, 2, 0.05f, Options::percent);

		public Titles() {
			super("titles", Group.SCREEN, Icon.TEXT, false);
		}

		public void draw(GuiGraphicsExtractor graphics, Runnable draw) {
			if (this.titles.on()) {
				scaled(graphics, graphics.guiWidth() / 2f, graphics.guiHeight() / 2f, 0, this.down.get(), this.size.get(), draw);
			}
		}

		public void drawMessage(GuiGraphicsExtractor graphics, Runnable draw) {
			if (this.messages.on()) {
				scaled(graphics, graphics.guiWidth() / 2f, graphics.guiHeight() - 68, 0, 0, this.messageSize.get(), draw);
			}
		}
	}

	/** What the game puts over the whole view. */
	public static final class Overlays extends Feature {
		private final Option.Range fire = this.options.number("fire_height", 0.4f, 0, 1, 0.05f, Options::percent);
		private final Option.Switch pumpkin = this.options.onOff("pumpkin", false);
		private final Option.Switch snow = this.options.onOff("powder_snow", false);
		private final Option.Switch portal = this.options.onOff("portal", false);
		private final Option.Switch nausea = this.options.onOff("nausea", false);
		private final Option.Switch totem = this.options.onOff("totem", true);

		public Overlays() {
			super("overlays", Group.SCREEN, Icon.FIRE, false);
		}

		public float fire() {
			return this.fire.get();
		}

		public boolean hides(String texture) {
			return !this.pumpkin.on() && texture.contains("pumpkin") || !this.snow.on() && texture.contains("powder_snow");
		}

		public boolean hidesPortal() {
			return !this.portal.on();
		}

		public boolean hidesNausea() {
			return !this.nausea.on();
		}

		public boolean hidesTotem() {
			return !this.totem.on();
		}
	}
}
