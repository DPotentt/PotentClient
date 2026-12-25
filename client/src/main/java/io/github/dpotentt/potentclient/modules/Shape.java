package io.github.dpotentt.potentclient.modules;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import io.github.dpotentt.potentclient.modules.Node.Kind;
import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.GameText;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.draw.Paint;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.draw.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;
import net.minecraft.world.item.ItemStack;

/** What a module draws. The list for the AI is in shared/src/modules/pieces.json. */
interface Shape {
	/** @param width and height of the area that belongs to the module */
	void draw(Canvas canvas, float width, float height);

	/** Larger things would only be mistakes. */
	int LARGEST = 4000;
	int MOST_REPEATS = 64;

	static Shape all(Read around, JsonArray list) {
		List<Shape> shapes = new ArrayList<>();
		for (JsonElement one : list) {
			shapes.add(one(around.other(one)));
		}
		Shape[] all = shapes.toArray(Shape[]::new);
		return (canvas, width, height) -> {
			for (Shape shape : all) {
				shape.draw(canvas, width, height);
			}
		};
	}

	private static Shape one(Read read) {
		Shape shape = make(read.word("shape", ""), read);
		Node needed = read.bool("if", true);
		boolean fades = read.has("opacity");
		Node opacity = read.number("opacity", 1);
		Module module = read.module();
		return (canvas, width, height) -> {
			module.spend();
			if (!needed.on()) {
				return;
			}
			if (!fades) {
				shape.draw(canvas, width, height);
				return;
			}
			float visible = Math.clamp(opacity.real(), 0, 1);
			if (visible > 0) {
				float before = canvas.fade(visible);
				shape.draw(canvas, width, height);
				canvas.opacity(before);
			}
		};
	}

	private static float size(Node node) {
		return Math.clamp(node.real(), 0, LARGEST);
	}

	private static Shape make(String kind, Read read) {
		return switch (kind) {
			case "text" -> text(read);
			case "box" -> box(read);
			case "circle" -> circle(read);
			case "line" -> line(read);
			case "bar" -> bar(read);
			case "graph" -> graph(read);
			case "icon" -> icon(read);
			case "item" -> item(read);
			case "face" -> face(read);
			case "edges" -> edges(read);
			case "group" -> group(read);
			case "repeat" -> repeat(read);
			default -> throw new ModuleException("there is no shape " + kind);
		};
	}

	private static Shape text(Read read) {
		Node text = read.text("text");
		Node x = read.number("x");
		Node y = read.number("y");
		Node color = read.color("color", Palette.WHITE);
		Node size = read.number("size", 1);
		Node shadow = read.bool("shadow", true);
		Node room = read.number("room", 0);
		float part = switch (read.word("align", "left")) {
			case "left" -> 0;
			case "center" -> 0.5f;
			case "right" -> 1;
			default -> throw new ModuleException("align is left, center or right");
		};
		Type type = switch (read.word("font", "minecraft")) {
			case "minecraft" -> null;
			case "smooth" -> Type.BODY;
			case "bold" -> Type.STRONG;
			default -> throw new ModuleException("font is minecraft, smooth or bold");
		};
		return new Shape() {
			private String last = "";
			private Component shown = Component.empty();

			@Override
			public void draw(Canvas canvas, float width, float height) {
				String now = text.text();
				if (!now.equals(this.last)) {
					this.last = now;
					this.shown = Component.literal(now);
				}
				float large = Math.clamp(size.real(), 0.1f, 20);
				if (now.isEmpty()) {
					return;
				}
				float before = canvas.zoom(x.real(), y.real(), large);
				float wide = type == null ? GameText.width(this.shown) : canvas.width(type, this.shown);
				float fits = room.real() > 0 && wide * large > room.real() ? room.real() / (wide * large) : 1;
				float inside = canvas.zoom(0, 0, Math.max(0.05f, fits));
				if (type == null) {
					GameText.draw(canvas, this.shown, -part * wide, 0, color.color(), shadow.on());
				} else {
					canvas.text(type, this.shown, -part * wide, 0, color.color());
				}
				canvas.zoomBack(inside);
				canvas.zoomBack(before);
			}
		};
	}

	private static Shape box(Read read) {
		Node x = read.number("x");
		Node y = read.number("y");
		Node w = read.number("w");
		Node h = read.number("h");
		Node color = read.color("color");
		Node second = read.has("color2") ? read.color("color2") : color;
		boolean right = switch (read.word("way", "down")) {
			case "right" -> true;
			case "down" -> false;
			default -> throw new ModuleException("way is down or right");
		};
		Node radius = read.number("radius", 0);
		boolean framed = read.has("line");
		Node line = read.color("line", 0);
		return (canvas, width, height) -> {
			Paint paint = right ? Paint.leftToRight(color.color(), second.color()) : Paint.topToBottom(color.color(), second.color());
			if (framed) {
				canvas.card(x.real(), y.real(), size(w), size(h), size(radius), paint, Paint.of(line.color()));
			} else {
				canvas.box(x.real(), y.real(), size(w), size(h), size(radius), paint);
			}
		};
	}

	private static Shape circle(Read read) {
		Node x = read.number("x");
		Node y = read.number("y");
		Node radius = read.number("radius");
		Node color = read.color("color");
		Node thickness = read.number("thickness", 0);
		return (canvas, width, height) -> {
			// Each size is a picture of its own, so there have to be limits.
			float r = Math.clamp(canvas.snap(radius.real()), 0, 150);
			if (thickness.real() > 0) {
				canvas.ring(x.real(), y.real(), r, thickness.real(), color.color());
			} else {
				canvas.box(x.real() - r, y.real() - r, 2 * r, 2 * r, r, color.color());
			}
		};
	}

	private static Shape line(Read read) {
		Node x1 = read.number("x1");
		Node y1 = read.number("y1");
		Node x2 = read.number("x2");
		Node y2 = read.number("y2");
		Node color = read.color("color");
		Node thickness = read.number("thickness", 1);
		return (canvas, width, height) -> {
			float across = x2.real() - x1.real();
			float down = y2.real() - y1.real();
			float thick = Math.clamp(thickness.real(), 0, 100);
			canvas.graphics().pose().pushMatrix().translate(x1.real(), y1.real()).rotate((float) Math.atan2(down, across));
			canvas.fill(0, -thick / 2, Math.min(LARGEST, (float) Math.hypot(across, down)), thick, color.color());
			canvas.moveBack();
		};
	}

	private static Shape bar(Read read) {
		Node x = read.number("x");
		Node y = read.number("y");
		Node w = read.number("w");
		Node h = read.number("h");
		Node value = read.number("value");
		Node color = read.color("color");
		Node background = read.color("background", 0x80000000);
		Node radius = read.number("radius", 0);
		String way = read.word("way", "right");
		if (!List.of("right", "left", "up", "down").contains(way)) {
			throw new ModuleException("way is right, left, up or down");
		}
		return (canvas, width, height) -> {
			float full = Math.clamp(value.real(), 0, 1);
			float left = x.real();
			float top = y.real();
			float wide = size(w);
			float high = size(h);
			canvas.box(left, top, wide, high, size(radius), background.color());
			if (full <= 0) {
				return;
			}
			switch (way) {
				case "left" -> canvas.box(left + wide * (1 - full), top, wide * full, high, size(radius), color.color());
				case "up" -> canvas.box(left, top + high * (1 - full), wide, high * full, size(radius), color.color());
				case "down" -> canvas.box(left, top, wide, high * full, size(radius), color.color());
				default -> canvas.box(left, top, wide * full, high, size(radius), color.color());
			}
		};
	}

	private static Shape graph(Read read) {
		Node x = read.number("x");
		Node y = read.number("y");
		Node w = read.number("w");
		Node h = read.number("h");
		Node value = read.number("value");
		Node highest = read.number("highest");
		Node color = read.color("color");
		return new Shape() {
			private final float[] values = new float[120];
			private int next;
			private long last;

			@Override
			public void draw(Canvas canvas, float width, float height) {
				long now = Util.getMillis();
				if (now - this.last >= 50) {
					this.last = now;
					this.values[this.next] = value.real();
					this.next = (this.next + 1) % this.values.length;
				}
				float step = size(w) / this.values.length;
				float high = size(h);
				for (int i = 0; i < this.values.length; i++) {
					float part = Math.clamp(this.values[(this.next + i) % this.values.length] / Math.max(0.001f, highest.real()), 0, 1);
					if (part > 0) {
						canvas.fill(x.real() + i * step, y.real() + high * (1 - part), step, high * part, color.color());
					}
				}
			}
		};
	}

	private static Shape icon(Read read) {
		Icon icon;
		try {
			icon = Icon.valueOf(read.word("icon", "").toUpperCase(Locale.ROOT));
		} catch (IllegalArgumentException e) {
			throw new ModuleException("there is no icon " + read.word("icon", ""));
		}
		Node x = read.number("x");
		Node y = read.number("y");
		Node color = read.color("color");
		Node size = read.number("size", 10);
		return (canvas, width, height) -> canvas.icon(icon, x.real(), y.real(), Math.clamp(size.real(), 1, 128), color.color());
	}

	private static Shape item(Read read) {
		Node item = read.text("item");
		Node x = read.number("x");
		Node y = read.number("y");
		Node size = read.number("size", 16);
		return new Shape() {
			private String last = "";
			private ItemStack known = ItemStack.EMPTY;

			private ItemStack find(String name) {
				Minecraft game = Minecraft.getInstance();
				switch (name) {
					case "held":
						return game.player.getMainHandItem();
					case "offhand":
						return game.player.getOffhandItem();
					case "head", "chest", "legs", "feet":
						return Values.worn(name);
					default:
						if (!name.equals(this.last)) {
							this.last = name;
							this.known = stack(name);
						}
						return this.known;
				}
			}

			@Override
			public void draw(Canvas canvas, float width, float height) {
				// Without a world, the game can't make any.
				if (Minecraft.getInstance().level == null || Minecraft.getInstance().player == null) {
					return;
				}
				ItemStack stack = this.find(item.text());
				if (!stack.isEmpty()) {
					float before = canvas.zoom(x.real(), y.real(), Math.clamp(size.real(), 1, 256) / 16);
					canvas.graphics().item(stack, 0, 0);
					canvas.zoomBack(before);
				}
			}
		};
	}

	/** @param name with or without {@code minecraft:} @return nothing in it if there is no such thing */
	static ItemStack stack(String name) {
		Identifier id = Identifier.tryParse(name);
		return id == null ? ItemStack.EMPTY : BuiltInRegistries.ITEM.getOptional(id).map(ItemStack::new).orElse(ItemStack.EMPTY);
	}

	private static Shape face(Read read) {
		Node x = read.number("x");
		Node y = read.number("y");
		Node size = read.number("size");
		return (canvas, width, height) -> {
			if (Minecraft.getInstance().player != null) {
				canvas.face(Minecraft.getInstance().player.getSkin(), x.real(), y.real(), (int) Math.clamp(size.real(), 1, 256));
			}
		};
	}

	private static Shape edges(Read read) {
		Node color = read.color("color");
		Node wide = read.number("width");
		return (canvas, width, height) -> {
			int strong = color.color();
			int none = strong & 0xFFFFFF;
			float reach = Math.clamp(wide.real(), 0, Math.min(width, height));
			canvas.fill(0, 0, width, reach, Paint.topToBottom(strong, none));
			canvas.fill(0, height - reach, width, reach, Paint.topToBottom(none, strong));
			canvas.fill(0, 0, reach, height, Paint.leftToRight(strong, none));
			canvas.fill(width - reach, 0, reach, height, Paint.leftToRight(none, strong));
		};
	}

	private static Shape group(Read read) {
		Shape inside = all(read, read.list("draw"));
		Node x = read.number("x", 0);
		Node y = read.number("y", 0);
		Node scale = read.number("scale", 1);
		return (canvas, width, height) -> {
			if (scale.real() <= 0) {
				return;
			}
			float before = canvas.zoom(x.real(), y.real(), Math.clamp(scale.real(), 0.05f, 20));
			inside.draw(canvas, width, height);
			canvas.zoomBack(before);
		};
	}

	private static Shape repeat(Read read) {
		Node times = read.number("times");
		Var count = new Var(Kind.NUMBER);
		Shape inside = all(new Read(read.from(), read.with(read.word("as", "i"), count.node), read.module()), read.list("draw"));
		return (canvas, width, height) -> {
			int all = (int) Math.clamp(times.number(), 0, MOST_REPEATS);
			for (int i = 0; i < all; i++) {
				count.set(i);
				inside.draw(canvas, width, height);
			}
		};
	}
}
