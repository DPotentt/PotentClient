package io.github.dpotentt.potentclient.ui.hub;

import io.github.dpotentt.potentclient.feature.Features;
import io.github.dpotentt.potentclient.feature.Option;
import io.github.dpotentt.potentclient.features.ParticleChoice;
import io.github.dpotentt.potentclient.features.Particles;
import io.github.dpotentt.potentclient.ui.Texts;
import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.options.OptionRows;
import io.github.dpotentt.potentclient.ui.widget.ActionRow;
import io.github.dpotentt.potentclient.ui.widget.Heading;
import io.github.dpotentt.potentclient.ui.widget.PartRow;
import io.github.dpotentt.potentclient.ui.widget.Row;
import io.github.dpotentt.potentclient.ui.widget.TextRow;
import io.github.dpotentt.potentclient.ui.widget.ToggleRow;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;

/** The groups of particles, the particles in a group, and everything about a single one. Each opens from the one before. */
final class ParticleRows {
	private static final float SMALL = 12;

	/** Whoever changes something here wants to see it, so the feature goes on with it. */
	private static final OptionRows.Change CHANGE = new OptionRows.Change() {
		@Override
		public void before(boolean step) {
		}

		@Override
		public void after() {
			Features.PARTICLES.turn(true);
			Features.PARTICLES.changed();
		}
	};

	private ParticleRows() {
	}

	/** The line that leads to all of this. */
	static Row entry(Hub hub) {
		ActionRow row = new ActionRow(Texts.of("particles.open"), Icon.RIGHT, input -> hub.openDetails(Features.PARTICLES.name(), all(hub)));
		row.hint(Features.PARTICLES.explanation());
		return row;
	}

	/** What is about all particles, and then the groups. */
	private static List<Row> all(Hub hub) {
		List<Row> rows = new ArrayList<>();
		rows.add(new TextRow(Features.PARTICLES.explanation(), 0));
		if (Features.PARTICLES.isDecided()) {
			rows.add(new TextRow(Texts.of("module.decides"), Palette.PURPLE_LIGHT));
		}
		rows.add(new ToggleRow(Texts.of("feature.on"), Features.PARTICLES::isOwnOn, () -> Features.PARTICLES.turn(!Features.PARTICLES.isOwnOn())));
		addLooks(rows, Features.PARTICLES.all, true, true);
		rows.add(new Heading(Texts.of("particles.groups")));
		for (Particles.Kind kind : Features.PARTICLES.kinds()) {
			List<Particles.One> members = kind.members();
			if (members.isEmpty()) {
				continue;
			}
			ParticlePicture picture = new ParticlePicture(members.getFirst());
			rows.add(new PartRow(kind.name(), (canvas, x, y, opacity) -> picture.draw(canvas, x, y, SMALL, opacity), kind.choice::isShown,
					() -> kind.isLookChanged() || members.stream().anyMatch(Particles.One::isChanged),
					() -> toggle(kind.choice), () -> hub.openDeeper(kind.name(), group(hub, kind, members))));
		}
		rows.add(new ActionRow(Texts.of("hud.reset"), Icon.UNDO, input -> {
			Features.PARTICLES.reset();
			hub.changeDetails(all(hub));
		}));
		return rows;
	}

	private static List<Row> group(Hub hub, Particles.Kind kind, List<Particles.One> members) {
		List<Row> rows = new ArrayList<>();
		rows.add(new ToggleRow(Texts.of("particles.shown"), kind.choice::isShown, () -> toggle(kind.choice)));
		addLooks(rows, kind.choice, true, true);
		if (members.size() > 1) {
			rows.add(new Heading(Texts.of("particles.single")));
			for (Particles.One one : members) {
				ParticlePicture picture = new ParticlePicture(one);
				rows.add(new PartRow(one.name(), (canvas, x, y, opacity) -> picture.draw(canvas, x, y, SMALL, opacity), one::isShown, one::isChanged, () -> {
					// Its switch shows whether it can be seen, so switching it on switches on the group as well.
					if (!one.isShown() && !kind.choice.isShown()) {
						toggle(kind.choice);
						if (one.choice.isShown()) {
							return;
						}
					}
					toggle(one.choice);
				}, () -> hub.openDeeper(one.name(), single(hub, one))));
			}
		}
		return rows;
	}

	private static List<Row> single(Hub hub, Particles.One one) {
		List<Row> rows = new ArrayList<>();
		rows.add(new Preview(one));
		if (!one.kind.choice.isShown()) {
			rows.add(new TextRow(Texts.of("particles.group_off", one.kind.name()), Palette.PURPLE_LIGHT));
		}
		if (one.isSource()) {
			rows.add(new TextRow(Texts.of("particles.source"), 0));
		}
		rows.add(new ToggleRow(Texts.of("particles.shown"), one.choice::isShown, () -> toggle(one.choice)));
		addLooks(rows, one.choice, !one.isSingle(), !one.isSource());
		rows.add(new ActionRow(Texts.of("hud.reset"), Icon.UNDO, input -> {
			one.reset();
			hub.changeDetails(single(hub, one));
		}));
		return rows;
	}

	private static void toggle(ParticleChoice choice) {
		Option.Switch shown = choice.shown;
		if (shown != null) {
			shown.set(!shown.own());
			CHANGE.after();
		}
	}

	private static void addLooks(List<Row> rows, ParticleChoice choice, boolean amount, boolean look) {
		for (Option<?> option : choice.looks()) {
			if (option == choice.amount ? amount : look) {
				rows.add(OptionRows.of(option, CHANGE));
			}
		}
	}

	/** How it will look, with its colour and its size. */
	private static final class Preview extends Row {
		private static final int HIGH = 58;
		private static final float NORMAL = 16;

		private final Particles.One one;
		private final ParticlePicture picture;

		private Preview(Particles.One one) {
			super(Component.empty(), HIGH);
			this.active = false;
			this.one = one;
			this.picture = new ParticlePicture(one);
		}

		@Override
		protected void draw(Canvas canvas, float lit) {
			canvas.clip(this.getX(), this.getY(), this.getWidth(), this.getHeight());
			this.picture.play(canvas, this.getX() + this.getWidth() / 2f, this.getY() + HIGH / 2f, NORMAL * this.one.size(), this.one.amount() > 0 ? 1 : 0.25f);
			canvas.unclip();
		}

		@Override
		protected float drawValue(Canvas canvas, float right, float middle, float lit) {
			return right;
		}

		@Override
		public int matches(String[] words) {
			return 0;
		}
	}
}
