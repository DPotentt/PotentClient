package io.github.dpotentt.potentclient.gametest;

import io.github.dpotentt.potentclient.hud.Anchor;
import io.github.dpotentt.potentclient.hud.HudElement;
import io.github.dpotentt.potentclient.hud.HudFrame;
import io.github.dpotentt.potentclient.feature.Option;
import io.github.dpotentt.potentclient.hud.HudLayout;
import io.github.dpotentt.potentclient.hud.HudSize;
import io.github.dpotentt.potentclient.hud.PotentHud;
import io.github.dpotentt.potentclient.hud.Spot;
import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.draw.Type;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** An element that only exists in the tests, where every number is known. */
final class TestElement implements HudElement {
	enum Side {
		LEFT, RIGHT
	}

	final Option.Switch background = Option.onOff("background", Component.literal("Background"), true);
	final Option.Range padding = Option.number("padding", Component.literal("Padding"), 5, 2, 12, 0.5f,
			number -> Component.literal(number + " px"));
	final Option.Choice<Side> side = Option.choice("side", Component.literal("Icon"), Side.LEFT,
			value -> Component.literal(value == Side.LEFT ? "Left" : "Right"));

	private final String name;
	private final Spot start;
	/** Lets it fail, like an element with a mistake in it. */
	boolean broken;
	int drawn;

	TestElement(String name, Spot start) {
		this.name = name;
		this.start = start;
	}

	/** Takes away the elements that Potent Client brings, so that only those of the test are there. */
	static void removeOthers() {
		HudLayout layout = PotentHud.layout();
		((List<?>) Hidden.get(HudLayout.class, layout, "registered")).clear();
		((List<?>) Hidden.get(HudLayout.class, layout, "items")).clear();
	}

	static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath("potent-client-gametest", path);
	}

	/** One at the top on the left. */
	static TestElement first() {
		return new TestElement("Test element", Spot.at(Anchor.TOP_LEFT, 4, 4));
	}

	/** Another one at the right side. */
	static TestElement second() {
		return new TestElement("Second element", Spot.at(Anchor.RIGHT, -4, 0));
	}

	@Override
	public Component name() {
		return Component.literal(this.name);
	}

	@Override
	public Component explanation() {
		return Component.literal("Only there to try out the editor.");
	}

	@Override
	public Spot start() {
		return this.start;
	}

	@Override
	public List<Option<?>> options() {
		return List.of(this.background, this.padding, this.side);
	}

	@Override
	public HudSize size(HudFrame frame) {
		return this.size();
	}

	HudSize size() {
		float around = 2 * this.padding.get();
		return new HudSize(around + 20 + Canvas.measure(Type.STRONG, this.name()) + 20, around + 16);
	}

	@Override
	public void draw(HudFrame frame) {
		if (this.broken) {
			// In the middle of something, so that the rest has to be put in order.
			frame.canvas().graphics().pose().pushMatrix().scale(5);
			frame.canvas().clip(0, 0, 1, 1);
			frame.canvas().fade(0.1f);
			throw new IllegalStateException("a mistake for the test");
		}
		this.drawn++;
		Canvas canvas = frame.canvas();
		HudSize size = this.size(frame);
		if (this.background.get()) {
			canvas.card(0, 0, size.width(), size.height(), 4, 0xB0100D17, Palette.LINE_LIT);
		}
		float middle = size.height() / 2;
		boolean left = this.side.get() == Side.LEFT;
		canvas.icon(Icon.FLASK, left ? this.padding.get() + 8 : size.width() - this.padding.get() - 8, middle, 13, Palette.PURPLE_LIGHT);
		canvas.text(Type.STRONG, this.name(), this.padding.get() + 20, middle, Palette.WHITE);
		// Something that the game draws itself. It can't make items as long as there is no world.
		if (Minecraft.getInstance().level != null) {
			int itemX = Math.round(left ? size.width() - this.padding.get() - 16 : this.padding.get());
			canvas.graphics().item(new ItemStack(Items.DIAMOND_PICKAXE), itemX, Math.round(middle - 8));
		}
	}
}
