package io.github.dpotentt.potentclient.ui.editor;

import io.github.dpotentt.potentclient.hud.HudItem;
import io.github.dpotentt.potentclient.feature.Option;
import io.github.dpotentt.potentclient.hud.Spot;
import io.github.dpotentt.potentclient.ui.Texts;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.options.OptionRows;
import io.github.dpotentt.potentclient.ui.widget.ActionRow;
import io.github.dpotentt.potentclient.ui.widget.GameRow;
import io.github.dpotentt.potentclient.ui.widget.NumberSlider;
import io.github.dpotentt.potentclient.ui.widget.Row;
import io.github.dpotentt.potentclient.ui.widget.TextRow;
import io.github.dpotentt.potentclient.ui.widget.ToggleRow;
import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;
import net.minecraft.network.chat.Component;

/** The lines with everything that can be set for an element of the HUD. */
public final class ItemOptions {
	/** Whoever shows the lines makes the changes, because they can be undone in the editor. */
	public interface Changes {
		/** Called before an option changes. @param step whether it is a step of its own, and not one of many small ones */
		void before(String what, boolean step);

		/** Changes the place, the size, or whether it is shown. */
		void spot(String what, HudItem item, UnaryOperator<Spot> change);

		/** Called after everything about an element has changed. */
		void after(HudItem item);
	}

	private ItemOptions() {
	}

	public static void toggle(HudItem item, Changes changes) {
		changes.spot("show", item, spot -> spot.shown(!spot.visible()));
	}

	public static List<Row> rows(HudItem item, Changes changes) {
		List<Row> made = new ArrayList<>();
		if (item.hasFailed()) {
			made.add(new TextRow(Texts.of("hud.failed"), Palette.WARNING));
		}
		if (item.isDecided()) {
			made.add(new TextRow(Texts.of("module.decides"), Palette.PURPLE_LIGHT));
		}
		Component explanation = item.element().explanation();
		if (explanation != null) {
			made.add(new TextRow(explanation, 0));
		}
		made.add(new ToggleRow(Texts.of("hud.shown"), () -> item.spot().visible(), () -> toggle(item, changes)));
		made.add(GameRow.of(new NumberSlider(Texts.of("hud.size"), () -> item.spot().scale(), Spot.SMALLEST, Spot.LARGEST, 0.05f,
				scale -> Component.literal(Math.round(scale * 100) + "%"),
				scale -> changes.spot("scale", item, spot -> spot.scaled(scale))), null));
		for (Option<?> option : item.element().options()) {
			String what = "option:" + item.id() + ":" + option.key();
			made.add(OptionRows.of(option, new OptionRows.Change() {
				@Override
				public void before(boolean step) {
					changes.before(what, step);
				}

				@Override
				public void after() {
				}
			}));
		}
		made.add(new ActionRow(Texts.of("hud.reset"), Icon.UNDO, input -> {
			changes.before("reset:" + item.id(), true);
			item.reset();
			changes.after(item);
		}));
		return made;
	}
}
