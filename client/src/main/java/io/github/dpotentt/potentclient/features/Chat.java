package io.github.dpotentt.potentclient.features;

import io.github.dpotentt.potentclient.feature.Feature;
import io.github.dpotentt.potentclient.feature.Option;
import io.github.dpotentt.potentclient.feature.Options;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/** Times in front of messages, more of them to look back at, and one line for the same thing said again and again. */
public final class Chat extends Feature {
	private final Option.Switch times = this.options.onOff("timestamps", false);
	private final Option.Switch wholeDay = this.options.onOff("whole_day", true);
	private final Option.Switch seconds = this.options.onOff("seconds", false);
	private final Option.Color color = this.options.color("time_color", 0xFFA78BFA);
	private final Option.Switch together = this.options.onOff("stack_messages", true);
	private final Option.Range history = this.options.number("history", 1000, 100, 10000, 100, Options::whole);

	private @Nullable String last;
	private @Nullable Component shown;
	private int count;

	public Chat() {
		super("chat", Group.SCREEN, Icon.CHAT, true);
	}

	public int history() {
		return this.history.whole();
	}

	/** @param uppermost the newest message that is there @return whether the next message is the same, so this one can go */
	public boolean repeats(Component next, @Nullable Component uppermost) {
		String text = next.getString();
		boolean same = this.together.on() && uppermost != null && uppermost == this.shown && text.equals(this.last) && !text.isBlank();
		this.count = same ? this.count + 1 : 1;
		this.last = text;
		return same;
	}

	/** @return the message with what belongs in front of and behind it */
	public Component dress(Component message) {
		Component result = message;
		if (this.times.on()) {
			String pattern = (this.wholeDay.on() ? "HH:mm" : "h:mm") + (this.seconds.on() ? ":ss" : "") + (this.wholeDay.on() ? "" : " a");
			String time = LocalTime.now().format(DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH));
			result = Component.empty().append(Component.literal(time + " ").withColor(this.color.now() & 0xFFFFFF)).append(result);
		}
		if (this.count > 1) {
			result = Component.empty().append(result).append(Component.literal(" ×" + this.count).withColor(0xA78BFA));
		}
		this.shown = result;
		return result;
	}
}
