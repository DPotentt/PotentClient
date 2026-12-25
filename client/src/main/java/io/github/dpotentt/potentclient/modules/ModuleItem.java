package io.github.dpotentt.potentclient.modules;

import io.github.dpotentt.potentclient.hud.Anchor;
import io.github.dpotentt.potentclient.hud.HudElement;
import io.github.dpotentt.potentclient.hud.HudFrame;
import io.github.dpotentt.potentclient.hud.HudSize;
import io.github.dpotentt.potentclient.hud.Spot;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import java.util.Locale;
import net.minecraft.network.chat.Component;

/** An element of the HUD that belongs to a module. The player can move it like all others. */
final class ModuleItem implements HudElement {
	private final Module module;
	private final String name;
	private final int number;
	private final Node width;
	private final Node height;
	private final Node shown;
	private final Shape shape;
	private final Spot start;

	ModuleItem(Module module, Read read, int number) {
		this.module = module;
		this.number = number;
		this.name = read.word("name", module.name());
		this.width = read.number("width");
		this.height = read.number("height");
		this.shown = read.bool("if", true);
		this.shape = Shape.all(read, read.list("draw"));
		Anchor at;
		try {
			at = Anchor.valueOf(read.word("at", "top_left").toUpperCase(Locale.ROOT));
		} catch (IllegalArgumentException e) {
			throw new ModuleException("the screen has no place called " + read.word("at", ""));
		}
		this.start = Spot.at(at, read.number("x", 0).real(), read.number("y", 0).real());
	}

	/** The same after the game starts again, so it is where the player has put it. */
	String id() {
		return "module/" + this.module.id().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "_") + "/" + this.number;
	}

	@Override
	public Component name() {
		return Component.literal(this.name);
	}

	@Override
	public Component explanation() {
		return Component.literal(this.module.name());
	}

	@Override
	public Icon icon() {
		return Icon.SPARK;
	}

	@Override
	public Spot start() {
		return this.start;
	}

	@Override
	public HudSize size(HudFrame frame) {
		float[] size = new float[2];
		this.module.element(() -> {
			if (frame.editing() || this.shown.on()) {
				size[0] = Math.clamp(this.width.real(), 1, 2000);
				size[1] = Math.clamp(this.height.real(), 1, 2000);
			}
		});
		return new HudSize(size[0], size[1]);
	}

	@Override
	public void draw(HudFrame frame) {
		HudSize size = this.size(frame);
		this.module.element(() -> this.shape.draw(frame.canvas(), size.width(), size.height()));
	}
}
