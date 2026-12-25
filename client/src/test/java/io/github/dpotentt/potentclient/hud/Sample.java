package io.github.dpotentt.potentclient.hud;

import io.github.dpotentt.potentclient.feature.Option;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/** An element for tests, with an option of every kind. */
public final class Sample implements HudElement {
	enum Color {
		WHITE, PURPLE
	}

	final Option.Switch background = Option.onOff("background", Component.literal("Background"), true);
	final Option.Range padding = Option.number("padding", Component.literal("Padding"), 4, 0, 10, 0.5f,
			number -> Component.literal(String.valueOf(number)));
	final Option.Choice<Color> color = Option.choice("color", Component.literal("Color"), Color.WHITE,
			one -> Component.literal(one.name()));
	Spot start = Spot.at(Anchor.TOP_LEFT, 4, 4);
	RuntimeException mistake;
	LinkageError outdated;

	public static Identifier id(String name) {
		return Identifier.fromNamespaceAndPath("sample", name);
	}

	@Override
	public Component name() {
		return Component.literal("Sample");
	}

	@Override
	public Spot start() {
		return this.start;
	}

	@Override
	public List<Option<?>> options() {
		return List.of(this.background, this.padding, this.color);
	}

	@Override
	public HudSize size(HudFrame frame) {
		if (this.mistake != null) {
			throw this.mistake;
		}
		if (this.outdated != null) {
			throw this.outdated;
		}
		return new HudSize(60, 20);
	}

	@Override
	public void draw(HudFrame frame) {
	}
}
