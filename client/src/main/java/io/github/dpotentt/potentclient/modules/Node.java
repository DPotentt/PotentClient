package io.github.dpotentt.potentclient.modules;

import java.util.Locale;
import java.util.function.DoubleSupplier;
import java.util.function.Supplier;

/**
 * A part of a formula that can be asked for its value again and again. Yes and no are 1 and 0, and a colour is a number as well, so
 * most formulas are worked out without making any objects.
 */
abstract class Node {
	enum Kind {
		NUMBER, BOOL, COLOR, TEXT
	}

	final Kind kind;

	private Node(Kind kind) {
		this.kind = kind;
	}

	abstract double number();

	abstract String text();

	final boolean on() {
		return this.number() != 0;
	}

	final int color() {
		return (int) this.number();
	}

	final float real() {
		return (float) this.number();
	}

	static Node of(Kind kind, DoubleSupplier value) {
		return new Node(kind) {
			@Override
			double number() {
				double found = value.getAsDouble();
				// Dividing by 0 and the like must not end up in the game.
				return Double.isFinite(found) ? found : 0;
			}

			@Override
			String text() {
				return switch (this.kind) {
					case BOOL -> this.on() ? "yes" : "no";
					case COLOR -> String.format(Locale.ROOT, "#%08X", this.color());
					default -> write(this.number());
				};
			}
		};
	}

	static Node number(DoubleSupplier value) {
		return of(Kind.NUMBER, value);
	}

	static Node bool(java.util.function.BooleanSupplier value) {
		return of(Kind.BOOL, () -> value.getAsBoolean() ? 1 : 0);
	}

	static Node text(Supplier<String> value) {
		return new Node(Kind.TEXT) {
			@Override
			double number() {
				return 0;
			}

			@Override
			String text() {
				String found = value.get();
				return found.length() > Formula.LONGEST_TEXT ? found.substring(0, Formula.LONGEST_TEXT) : found;
			}
		};
	}

	static Node constant(Kind kind, double value) {
		return of(kind, () -> value);
	}

	/** Whole numbers without a point, others with up to two digits after it. */
	static String write(double number) {
		if (Math.abs(number - Math.rint(number)) < 0.005) {
			return Long.toString((long) Math.rint(number));
		}
		String text = String.format(Locale.ROOT, "%.2f", number);
		return text.endsWith("0") ? text.substring(0, text.length() - 1) : text;
	}
}
