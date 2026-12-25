package io.github.dpotentt.potentclient.modules;

import io.github.dpotentt.potentclient.feature.Tint;
import io.github.dpotentt.potentclient.modules.Node.Kind;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.DoubleBinaryOperator;
import java.util.function.DoubleUnaryOperator;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import net.minecraft.util.Util;
import org.jspecify.annotations.Nullable;

/** What a formula can call. The list for the AI is in shared/src/modules/pieces.json. */
final class Functions {
	private Functions() {
	}

	private static Node one(List<Node> with, DoubleUnaryOperator work) {
		Node a = with.get(0);
		return Node.number(() -> work.applyAsDouble(a.number()));
	}

	private static Node two(List<Node> with, DoubleBinaryOperator work) {
		Node a = with.get(0);
		Node b = with.get(1);
		return Node.number(() -> work.applyAsDouble(a.number(), b.number()));
	}

	private static Node words(List<Node> with, UnaryOperator<String> work) {
		Node a = with.get(0);
		return Node.text(() -> work.apply(a.text()));
	}

	private static Node about(List<Node> with, Function<String, Number> ask) {
		Node a = with.get(0);
		return Node.number(() -> ask.apply(a.text()).doubleValue());
	}

	/** @return nothing if there is no such function */
	static @Nullable Node call(String name, List<Node> with) {
		String kinds = kinds(name);
		if (kinds == null) {
			return null;
		}
		if (kinds.length() != with.size()) {
			throw new ModuleException(name + " takes " + kinds.length() + " things");
		}
		for (int i = 0; i < with.size(); i++) {
			Formula.expect(with.get(i), switch (kinds.charAt(i)) {
				case 't' -> Kind.TEXT;
				case 'c' -> Kind.COLOR;
				default -> Kind.NUMBER;
			}, name);
		}
		return make(name, with);
	}

	/** What goes into it: n for a number, t for a text, c for a colour. */
	private static @Nullable String kinds(String name) {
		return switch (name) {
			case "abs", "floor", "ceil", "round", "sqrt", "sign", "sin", "cos", "wave", "slot_item", "slot_count", "clock", "rainbow" -> "n";
			case "min", "max", "pow", "atan2", "random", "smooth", "text" -> "nn";
			case "clamp", "lerp", "rgb", "hsv" -> "nnn";
			case "since", "key", "effect", "effect_level", "count", "armor_item", "armor_durability", "upper", "lower", "title", "length" -> "t";
			case "contains", "starts" -> "tt";
			case "replace" -> "ttt";
			case "part" -> "tnn";
			case "repeat" -> "tn";
			case "mix" -> "ccn";
			case "alpha" -> "cn";
			default -> null;
		};
	}

	private static Node make(String name, List<Node> with) {
		return switch (name) {
			case "min" -> two(with, Math::min);
			case "max" -> two(with, Math::max);
			case "abs" -> one(with, Math::abs);
			case "floor" -> one(with, Math::floor);
			case "ceil" -> one(with, Math::ceil);
			case "round" -> one(with, Math::rint);
			case "sqrt" -> one(with, Math::sqrt);
			case "pow" -> two(with, Math::pow);
			case "sign" -> one(with, Math::signum);
			case "clamp" -> {
				Node value = with.get(0);
				Node lowest = with.get(1);
				Node highest = with.get(2);
				yield Node.number(() -> Math.max(lowest.number(), Math.min(highest.number(), value.number())));
			}
			case "lerp" -> {
				Node from = with.get(0);
				Node to = with.get(1);
				Node part = with.get(2);
				yield Node.number(() -> from.number() + (to.number() - from.number()) * part.number());
			}
			case "sin" -> one(with, degrees -> Math.sin(Math.toRadians(degrees)));
			case "cos" -> one(with, degrees -> Math.cos(Math.toRadians(degrees)));
			case "atan2" -> two(with, (y, x) -> Math.toDegrees(Math.atan2(y, x)));
			case "random" -> two(with, (from, to) -> from + (to - from) * ThreadLocalRandom.current().nextDouble());
			case "wave" -> one(with, seconds -> 0.5 - 0.5 * Math.cos(turn(seconds) * 2 * Math.PI));
			case "smooth" -> new Smooth(with.get(0), with.get(1)).node();
			case "since" -> about(with, Happenings::since);
			case "key" -> {
				Node key = with.get(0);
				yield Node.bool(() -> Keys.isDown(key.text()));
			}
			case "effect" -> about(with, Values::effect);
			case "effect_level" -> about(with, Values::effectLevel);
			case "count" -> about(with, Values::count);
			case "armor_item" -> words(with, place -> Values.id(Values.worn(place)));
			case "armor_durability" -> about(with, place -> Values.durability(Values.worn(place)));
			case "slot_item" -> {
				Node slot = with.get(0);
				yield Node.text(() -> Values.id(Values.slot((int) slot.number())));
			}
			case "slot_count" -> one(with, slot -> Values.slot((int) slot).getCount());
			case "text" -> {
				Node number = with.get(0);
				Node digits = with.get(1);
				yield Node.text(() -> String.format(Locale.ROOT, "%." + (int) Math.clamp(digits.number(), 0, 6) + "f", number.number()));
			}
			case "clock" -> {
				Node seconds = with.get(0);
				yield Node.text(() -> clock((long) seconds.number()));
			}
			case "upper" -> words(with, text -> text.toUpperCase(Locale.ROOT));
			case "lower" -> words(with, text -> text.toLowerCase(Locale.ROOT));
			case "title" -> words(with, Functions::title);
			case "length" -> about(with, String::length);
			case "part" -> {
				Node text = with.get(0);
				Node from = with.get(1);
				Node to = with.get(2);
				yield Node.text(() -> {
					String whole = text.text();
					int first = Math.clamp((int) from.number(), 0, whole.length());
					return whole.substring(first, Math.clamp((int) to.number(), first, whole.length()));
				});
			}
			case "contains" -> {
				Node text = with.get(0);
				Node what = with.get(1);
				yield Node.bool(() -> text.text().toLowerCase(Locale.ROOT).contains(what.text().toLowerCase(Locale.ROOT)));
			}
			case "starts" -> {
				Node text = with.get(0);
				Node what = with.get(1);
				yield Node.bool(() -> text.text().toLowerCase(Locale.ROOT).startsWith(what.text().toLowerCase(Locale.ROOT)));
			}
			case "replace" -> {
				Node text = with.get(0);
				Node what = with.get(1);
				Node by = with.get(2);
				yield Node.text(() -> what.text().isEmpty() ? text.text() : text.text().replace(what.text(), by.text()));
			}
			case "repeat" -> {
				Node text = with.get(0);
				Node times = with.get(1);
				yield Node.text(() -> text.text().repeat((int) Math.clamp(times.number(), 0, 40)));
			}
			case "rgb" -> {
				Node red = with.get(0);
				Node green = with.get(1);
				Node blue = with.get(2);
				yield Node.of(Kind.COLOR, () -> 0xFF000000 | part(red) << 16 | part(green) << 8 | part(blue));
			}
			case "hsv" -> {
				Node hue = with.get(0);
				Node strength = with.get(1);
				Node brightness = with.get(2);
				yield Node.of(Kind.COLOR, () -> 0xFF000000 | Tint.rgb((float) (hue.number() / 360 - Math.floor(hue.number() / 360)),
						Math.clamp(strength.real(), 0, 1), Math.clamp(brightness.real(), 0, 1)));
			}
			case "mix" -> {
				Node from = with.get(0);
				Node to = with.get(1);
				Node part = with.get(2);
				yield Node.of(Kind.COLOR, () -> Palette.mix(from.color(), to.color(), part.real()));
			}
			case "alpha" -> {
				Node color = with.get(0);
				Node opacity = with.get(1);
				yield Node.of(Kind.COLOR, () -> color.color() & 0xFFFFFF | (int) (Math.clamp(opacity.number(), 0, 1) * 255) << 24);
			}
			case "rainbow" -> {
				Node seconds = with.get(0);
				yield Node.of(Kind.COLOR, () -> 0xFF000000 | Tint.rgb((float) turn(seconds.number()), 0.65f, 1));
			}
			default -> throw new ModuleException("there is no function " + name);
		};
	}

	private static int part(Node color) {
		return (int) Math.clamp(color.number(), 0, 255);
	}

	/** How far a round that takes so many seconds has come, from 0 to 1. */
	private static double turn(double seconds) {
		double round = Math.max(0.05, seconds) * 1000;
		return Util.getMillis() % round / round;
	}

	private static String clock(long seconds) {
		long positive = Math.max(0, seconds);
		return positive >= 3600 ? String.format(Locale.ROOT, "%d:%02d:%02d", positive / 3600, positive / 60 % 60, positive % 60)
				: String.format(Locale.ROOT, "%d:%02d", positive / 60, positive % 60);
	}

	private static String title(String id) {
		StringBuilder words = new StringBuilder();
		for (String word : id.substring(id.indexOf(':') + 1).split("[_ ]+")) {
			if (!word.isEmpty()) {
				words.append(words.isEmpty() ? "" : " ").append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
			}
		}
		return words.toString();
	}

	/** Follows a number. It remembers where it was, so every place in a module has one of its own. */
	private static final class Smooth {
		private final Node target;
		private final Node seconds;
		private double now = Double.NaN;
		private long last;

		Smooth(Node target, Node seconds) {
			this.target = target;
			this.seconds = seconds;
		}

		Node node() {
			return Node.number(this::follow);
		}

		private double follow() {
			long time = Util.getMillis();
			double to = this.target.number();
			if (Double.isNaN(this.now) || time - this.last > 1000) {
				this.now = to;
			} else {
				// After that many seconds, 95 % of the way is done.
				this.now += (to - this.now) * (1 - Math.exp(-3 * (time - this.last) / 1000.0 / Math.max(0.01, this.seconds.number())));
			}
			this.last = time;
			return this.now;
		}
	}
}
