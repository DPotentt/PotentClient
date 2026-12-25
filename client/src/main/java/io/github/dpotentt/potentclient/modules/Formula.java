package io.github.dpotentt.potentclient.modules;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;
import io.github.dpotentt.potentclient.modules.Node.Kind;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads a formula such as {@code combo >= 5 ? #FFD700 : color}. The same language is checked in Rust before a module reaches a player
 * (shared/src/modules/formula.rs), and described for the AI there.
 */
final class Formula {
	static final int LONGEST_TEXT = 400;
	private static final int DEEPEST = 60;

	/** What the names in a formula mean. */
	interface Scope {
		/** @return nothing if there is no such name */
		@org.jspecify.annotations.Nullable Node find(String name);
	}

	private final String source;
	private final Scope scope;
	private int at;
	private int depth;

	private Formula(String source, Scope scope) {
		this.source = source;
		this.scope = scope;
	}

	/** A number and yes or no can be written without quotes in the file. */
	static Node read(JsonElement from, Scope scope) {
		if (!(from instanceof JsonPrimitive value)) {
			throw new ModuleException("a formula is missing");
		}
		if (value.isNumber()) {
			return Node.constant(Kind.NUMBER, value.getAsDouble());
		}
		if (value.isBoolean()) {
			return Node.constant(Kind.BOOL, value.getAsBoolean() ? 1 : 0);
		}
		return read(value.getAsString(), scope);
	}

	static Node read(String source, Scope scope) {
		Formula formula = new Formula(source, scope);
		Node whole = formula.choice();
		formula.skip();
		if (formula.at < source.length()) {
			throw formula.wrong("there is something after its end");
		}
		return whole;
	}

	static Node read(JsonElement from, Scope scope, Kind kind) {
		return expect(read(from, scope), kind, from.toString());
	}

	static Node expect(Node found, Kind kind, String where) {
		if (found.kind != kind) {
			throw new ModuleException(where + " is " + found.kind + " instead of " + kind);
		}
		return found;
	}

	private ModuleException wrong(String why) {
		return new ModuleException("\"" + this.source + "\": " + why + " at " + this.at);
	}

	private void skip() {
		while (this.at < this.source.length() && Character.isWhitespace(this.source.charAt(this.at))) {
			this.at++;
		}
	}

	private boolean take(String sign) {
		this.skip();
		if (this.source.startsWith(sign, this.at)) {
			this.at += sign.length();
			return true;
		}
		return false;
	}

	private void need(String sign) {
		if (!this.take(sign)) {
			throw this.wrong(sign + " is missing");
		}
	}

	private Node choice() {
		if (++this.depth > DEEPEST) {
			throw this.wrong("too much inside of each other");
		}
		Node first = this.either();
		if (this.take("?")) {
			Node yes = this.choice();
			this.need(":");
			Node no = this.choice();
			expect(first, Kind.BOOL, this.source);
			expect(no, yes.kind, this.source);
			first = this.choose(first, yes, no);
		}
		this.depth--;
		return first;
	}

	private Node choose(Node which, Node yes, Node no) {
		return yes.kind == Kind.TEXT ? Node.text(() -> which.on() ? yes.text() : no.text())
				: Node.of(yes.kind, () -> which.on() ? yes.number() : no.number());
	}

	private Node either() {
		Node left = this.both();
		while (this.take("||")) {
			Node a = expect(left, Kind.BOOL, this.source);
			Node b = expect(this.both(), Kind.BOOL, this.source);
			left = Node.bool(() -> a.on() || b.on());
		}
		return left;
	}

	private Node both() {
		Node left = this.compared();
		while (this.take("&&")) {
			Node a = expect(left, Kind.BOOL, this.source);
			Node b = expect(this.compared(), Kind.BOOL, this.source);
			left = Node.bool(() -> a.on() && b.on());
		}
		return left;
	}

	private Node compared() {
		Node a = this.sum();
		if (this.take("==")) {
			return this.same(a, this.sum(), true);
		} else if (this.take("!=")) {
			return this.same(a, this.sum(), false);
		} else if (this.take("<=")) {
			Node b = this.numbers(a, this.sum());
			return Node.bool(() -> a.number() <= b.number());
		} else if (this.take(">=")) {
			Node b = this.numbers(a, this.sum());
			return Node.bool(() -> a.number() >= b.number());
		} else if (this.take("<")) {
			Node b = this.numbers(a, this.sum());
			return Node.bool(() -> a.number() < b.number());
		} else if (this.take(">")) {
			Node b = this.numbers(a, this.sum());
			return Node.bool(() -> a.number() > b.number());
		}
		return a;
	}

	/** @return the second */
	private Node numbers(Node a, Node b) {
		expect(a, Kind.NUMBER, this.source);
		return expect(b, Kind.NUMBER, this.source);
	}

	private Node same(Node a, Node b, boolean wanted) {
		expect(b, a.kind, this.source);
		return a.kind == Kind.TEXT ? Node.bool(() -> a.text().equalsIgnoreCase(b.text()) == wanted) : Node.bool(() -> a.number() == b.number() == wanted);
	}

	private Node sum() {
		Node left = this.product();
		while (true) {
			Node a = left;
			if (this.take("+")) {
				Node b = this.product();
				left = a.kind == Kind.TEXT || b.kind == Kind.TEXT ? Node.text(() -> a.text() + b.text())
						: Node.number(this.plus(a, this.numbers(a, b)));
			} else if (this.take("-")) {
				Node b = this.numbers(a, this.product());
				left = Node.number(() -> a.number() - b.number());
			} else {
				return left;
			}
		}
	}

	private java.util.function.DoubleSupplier plus(Node a, Node b) {
		return () -> a.number() + b.number();
	}

	private Node product() {
		Node left = this.signed();
		while (true) {
			Node a = left;
			if (this.take("*")) {
				Node b = this.numbers(a, this.signed());
				left = Node.number(() -> a.number() * b.number());
			} else if (this.take("/")) {
				Node b = this.numbers(a, this.signed());
				left = Node.number(() -> a.number() / b.number());
			} else if (this.take("%")) {
				Node b = this.numbers(a, this.signed());
				left = Node.number(() -> {
					double by = b.number();
					return a.number() - by * Math.floor(a.number() / by);
				});
			} else {
				return left;
			}
		}
	}

	private Node signed() {
		this.skip();
		if (this.take("-")) {
			Node a = expect(this.signed(), Kind.NUMBER, this.source);
			return Node.number(() -> -a.number());
		}
		if (this.at + 1 < this.source.length() && this.source.charAt(this.at) == '!' && this.source.charAt(this.at + 1) != '=') {
			this.at++;
			Node a = expect(this.signed(), Kind.BOOL, this.source);
			return Node.bool(() -> !a.on());
		}
		return this.single();
	}

	private Node single() {
		this.skip();
		if (this.at >= this.source.length()) {
			throw this.wrong("it ends too early");
		}
		char first = this.source.charAt(this.at);
		if (this.take("(")) {
			Node inside = this.choice();
			this.need(")");
			return inside;
		}
		if (first == '\'') {
			String text = this.quoted();
			return Node.text(() -> text);
		}
		if (first == '#') {
			return this.color();
		}
		if (Character.isDigit(first) || first == '.') {
			int from = this.at;
			while (this.at < this.source.length() && (Character.isDigit(this.source.charAt(this.at)) || this.source.charAt(this.at) == '.')) {
				this.at++;
			}
			try {
				return Node.constant(Kind.NUMBER, Double.parseDouble(this.source.substring(from, this.at)));
			} catch (NumberFormatException e) {
				throw this.wrong("that isn't a number");
			}
		}
		String name = this.name();
		if (name.equals("true") || name.equals("false")) {
			return Node.constant(Kind.BOOL, name.equals("true") ? 1 : 0);
		}
		if (this.take("(")) {
			List<Node> with = new ArrayList<>();
			if (!this.take(")")) {
				do {
					with.add(this.choice());
				} while (this.take(","));
				this.need(")");
			}
			Node made = Functions.call(name, with);
			if (made == null) {
				throw this.wrong("there is no function " + name);
			}
			return made;
		}
		Node known = this.scope.find(name);
		if (known == null) {
			throw this.wrong("nothing is called " + name);
		}
		return known;
	}

	private String name() {
		int from = this.at;
		while (this.at < this.source.length() && (Character.isLetterOrDigit(this.source.charAt(this.at)) || this.source.charAt(this.at) == '_')) {
			this.at++;
		}
		if (from == this.at) {
			throw this.wrong("something is missing");
		}
		return this.source.substring(from, this.at);
	}

	/** Between single quotes. A backslash is in front of a quote that belongs to the text. */
	private String quoted() {
		StringBuilder text = new StringBuilder();
		for (this.at++; this.at < this.source.length(); this.at++) {
			char next = this.source.charAt(this.at);
			if (next == '\'') {
				this.at++;
				return text.toString();
			}
			if (next == '\\' && this.at + 1 < this.source.length()) {
				next = this.source.charAt(++this.at);
			}
			text.append(next);
		}
		throw this.wrong("a quote is missing");
	}

	private Node color() {
		int from = ++this.at;
		while (this.at < this.source.length() && Character.digit(this.source.charAt(this.at), 16) >= 0) {
			this.at++;
		}
		return Node.constant(Kind.COLOR, color(this.source.substring(from, this.at)));
	}

	/** @param digits six for the colour, or eight with the opacity in front */
	static int color(String digits) {
		String plain = digits.startsWith("#") ? digits.substring(1) : digits;
		if (plain.length() != 6 && plain.length() != 8) {
			throw new ModuleException("#" + plain + " isn't a colour");
		}
		try {
			int color = Integer.parseUnsignedInt(plain, 16);
			return plain.length() == 6 ? color | 0xFF000000 : color;
		} catch (NumberFormatException e) {
			throw new ModuleException("#" + plain + " isn't a colour");
		}
	}
}
