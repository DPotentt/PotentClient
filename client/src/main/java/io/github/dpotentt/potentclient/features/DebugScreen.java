package io.github.dpotentt.potentclient.features;

import io.github.dpotentt.potentclient.feature.Feature;
import io.github.dpotentt.potentclient.feature.Option;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/** The screen behind the F3 key, in colours that make it easier to read. */
public final class DebugScreen extends Feature {
	private final Option.Color name = this.options.color("name_color", 0xFFC084FC);
	private final Option.Color value = this.options.color("value_color", Palette.WHITE);
	private final Option.Switch axes = this.options.onOff("axis_colors", true);
	private final Option.Switch background = this.options.onOff("background", true);
	private final Option.Color backgroundColor = this.options.color("background_color", 0x990B0910);
	private final Option.Color title = this.options.color("title_color", 0xCC4C1D95);
	private final Option.Switch shadow = this.options.onOff("shadow", true);
	private final Option.Switch crosshair = this.options.onOff("f3_hides_crosshair", false);
	private final Option.Switch scoreboard = this.options.onOff("f3_hides_scoreboard", true);
	private final Option.Switch bossBars = this.options.onOff("f3_hides_boss_bars", true);

	public DebugScreen() {
		super("debug_screen", Group.SCREEN, Icon.BUG, true);
	}

	private static boolean isOpen() {
		return Minecraft.getInstance().debugEntries.isOverlayVisible();
	}

	public boolean hidesCrosshair() {
		return this.isOn() && this.crosshair.on() && isOpen();
	}

	public boolean hidesScoreboard() {
		return this.isOn() && this.scoreboard.on() && isOpen();
	}

	public boolean hidesBossBars() {
		return this.isOn() && this.bossBars.on() && isOpen();
	}

	public int background(boolean title) {
		return !this.background.on() ? 0 : title ? this.title.now() : this.backgroundColor.now();
	}

	public int nameColor() {
		return this.name.now();
	}

	public int valueColor() {
		return this.value.now();
	}

	public boolean hasShadow() {
		return this.shadow.on();
	}

	/** @param line such as "XYZ: 1.0 / 2.0 / 3.0" @return the same with colours */
	public Component colored(String line) {
		int end = line.indexOf(": ");
		if (end < 0) {
			return Component.literal(line).withColor(this.value.now() & 0xFFFFFF);
		}
		MutableComponent all = Component.literal(line.substring(0, end + 2)).withColor(this.name.now() & 0xFFFFFF);
		return all.append(this.value(line.substring(end + 2)));
	}

	/** Three numbers with slashes or commas between them are a place: X is red, Y is green and Z is blue. */
	public Component value(String text) {
		int plain = this.value.now() & 0xFFFFFF;
		if (this.axes.on()) {
			for (String between : new String[] {" / ", ", ", " "}) {
				String[] parts = text.split(between, -1);
				if (parts.length == 3 && isNumber(parts[0]) && isNumber(parts[1]) && isNumber(parts[2])) {
					return Component.literal(parts[0]).withColor(0xF87171).append(Component.literal(between).withColor(plain))
							.append(Component.literal(parts[1]).withColor(0x4ADE80)).append(Component.literal(between).withColor(plain))
							.append(Component.literal(parts[2]).withColor(0x60A5FA));
				}
			}
		}
		return Component.literal(text).withColor(plain);
	}

	private static boolean isNumber(String text) {
		return !text.isEmpty() && text.length() < 24 && text.chars().allMatch(sign -> sign >= '0' && sign <= '9' || sign == '.' || sign == '-')
				&& text.chars().anyMatch(Character::isDigit);
	}
}
