package io.github.dpotentt.potentclient.ui.hub;

import io.github.dpotentt.potentclient.PotentClient;
import io.github.dpotentt.potentclient.game.GameDetails;
import io.github.dpotentt.potentclient.performance.Performance;
import io.github.dpotentt.potentclient.performance.Report;
import io.github.dpotentt.potentclient.performance.Summary;
import io.github.dpotentt.potentclient.ui.Texts;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.widget.ActionRow;
import io.github.dpotentt.potentclient.ui.widget.CopyRow;
import io.github.dpotentt.potentclient.ui.widget.GraphRow;
import io.github.dpotentt.potentclient.ui.widget.Heading;
import io.github.dpotentt.potentclient.ui.widget.InfoRow;
import io.github.dpotentt.potentclient.ui.widget.NumbersRow;
import io.github.dpotentt.potentclient.ui.widget.Row;
import io.github.dpotentt.potentclient.ui.widget.TextRow;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/** How well the game ran in the last minute of playing, and what keeps it from being faster. */
final class PerformancePage extends Page {
	private final Hub hub;

	PerformancePage(Hub hub) {
		super(Icon.GAUGE, Texts.of("page.performance"));
		this.hub = hub;
	}

	/** There has been more playing since. */
	@Override
	void comeBack() {
		this.forget();
	}

	@Override
	protected void fill(List<Row> rows) {
		Report report = Performance.report(Minecraft.getInstance());
		if (!report.isEnough()) {
			rows.add(new TextRow(Texts.of("performance.too_little"), Palette.PURPLE));
			return;
		}
		Summary all = report.summary();
		rows.add(new Heading(Texts.of("performance.title", Math.round(all.seconds()))));
		rows.add(new NumbersRow(List.of(
				new NumbersRow.Number(Texts.of("performance.average"), whole(all.average())),
				new NumbersRow.Number(Texts.of("performance.slow"), whole(Summary.perSecond(all.slow()))),
				new NumbersRow.Number(Texts.of("performance.slowest"), whole(Summary.perSecond(all.slowest()))),
				new NumbersRow.Number(Texts.of("performance.stutters"), whole(all.stutters())))));
		Row graph = new GraphRow(Texts.of("performance.graph"), report.times());
		graph.hint(Texts.of("performance.graph.hint"));
		rows.add(graph);
		Report.Brake brake = report.brake();
		rows.add(new TextRow(Texts.of("performance.brake." + brake.name().toLowerCase(Locale.ROOT)),
				brake == Report.Brake.UNKNOWN ? Palette.FAINT : Palette.PURPLE));

		rows.add(new Heading(Texts.of("performance.frame")));
		rows.add(info("usual", millis(all.usual())));
		rows.add(info("part95", millis(all.part95())));
		rows.add(info("part99", millis(all.slow())));
		rows.add(info("longest", millis(all.longest())));
		rows.add(info("card", report.card() > 0 ? millis(report.card()) : Texts.of("performance.not_told")));

		if (report.used() != null) {
			rows.add(new Heading(Texts.of("performance.computer")));
			rows.add(info("drawing", percent(report.used().drawing())));
			rows.add(info("processor", percent(report.used().processor())));
			long most = Runtime.getRuntime().maxMemory();
			rows.add(info("memory", Texts.of("performance.memory.value", gigabytes(report.used().memory()), gigabytes(most))));
			rows.add(info("tidying", Texts.of("performance.tidying.value", report.used().tidying())));
			if (report.used().memory() > most * 0.92 && report.used().tidying() > 1000) {
				rows.add(new TextRow(Texts.of("performance.more_memory"), Palette.WARNING));
			}
		}
		rows.add(new Heading(Texts.of("performance.more")));
		rows.add(new CopyRow(Texts.of("performance.copy"), Texts.of("performance.copy.hint"),
				() -> report.text() + "\n" + GameDetails.read().report(PotentClient.link())));
		ActionRow again = new ActionRow(Texts.of("performance.again"), Icon.REDO, input -> {
			Performance.clear();
			this.hub.open(Hub.Place.PERFORMANCE);
		});
		again.hint(Texts.of("performance.again.hint"));
		rows.add(again);
	}

	private static Row info(String key, Component value) {
		Row row = new InfoRow(Texts.of("performance." + key), value);
		row.hint(Texts.of("performance." + key + ".hint"));
		return row;
	}

	private static Component whole(double number) {
		return Component.literal(Long.toString(Math.round(number)));
	}

	private static Component millis(double number) {
		return Component.literal(String.format(Locale.ROOT, number < 100 ? "%.1f ms" : "%.0f ms", number));
	}

	private static Component percent(double part) {
		return Component.literal(Math.round(part * 100) + "%");
	}

	private static String gigabytes(long bytes) {
		return String.format(Locale.ROOT, "%.1f GB", bytes / (double) (1 << 30));
	}
}
