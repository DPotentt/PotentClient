package io.github.dpotentt.potentclient.modules;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import io.github.dpotentt.potentclient.modules.Node.Kind;
import org.jspecify.annotations.Nullable;

/** One shape or action from a module's file, together with the names that its formulas can use. */
record Read(JsonObject from, Formula.Scope scope, Module module) {
	Node number(String name) {
		return this.need(name, Kind.NUMBER);
	}

	Node number(String name, double without) {
		return this.from.has(name) ? this.number(name) : Node.constant(Kind.NUMBER, without);
	}

	Node color(String name) {
		return this.need(name, Kind.COLOR);
	}

	Node color(String name, int without) {
		return this.from.has(name) ? this.color(name) : Node.constant(Kind.COLOR, without);
	}

	Node bool(String name, boolean without) {
		return this.from.has(name) ? this.need(name, Kind.BOOL) : Node.constant(Kind.BOOL, without ? 1 : 0);
	}

	Node text(String name) {
		return this.need(name, Kind.TEXT);
	}

	private Node need(String name, Kind kind) {
		if (!this.from.has(name)) {
			throw new ModuleException(name + " is missing in " + this.from);
		}
		return Formula.read(this.from.get(name), this.scope, kind);
	}

	boolean has(String name) {
		return this.from.has(name);
	}

	/** One of a few words that are written without quotes inside. */
	String word(String name, String without) {
		return this.from.get(name) instanceof JsonPrimitive word ? word.getAsString() : without;
	}

	JsonArray list(String name) {
		return this.from.get(name) instanceof JsonArray list ? list : new JsonArray();
	}

	Read other(JsonElement from) {
		return this.other(from, this.scope);
	}

	Read other(JsonElement from, Formula.Scope scope) {
		if (!(from instanceof JsonObject object)) {
			throw new ModuleException(from + " should be in braces");
		}
		return new Read(object, scope, this.module);
	}

	/** The names from outside, and one more. */
	Formula.Scope with(String name, Node value) {
		return new Formula.Scope() {
			@Override
			public @Nullable Node find(String asked) {
				return asked.equals(name) ? value : Read.this.scope.find(asked);
			}
		};
	}
}
