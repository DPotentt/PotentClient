package io.github.dpotentt.potentclient.modules;

import io.github.dpotentt.potentclient.modules.Node.Kind;

/** Something that a module remembers: one of its own values, one of the player's options, or how often something was repeated. */
final class Var {
	final Kind kind;
	final Node node;
	private double number;
	private String text = "";

	Var(Kind kind) {
		this.kind = kind;
		this.node = kind == Kind.TEXT ? Node.text(() -> this.text) : Node.of(kind, () -> this.number);
	}

	void set(Node from) {
		if (this.kind == Kind.TEXT) {
			this.text = from.text();
		} else {
			this.number = from.number();
		}
	}

	void set(double number) {
		this.number = number;
	}
}
