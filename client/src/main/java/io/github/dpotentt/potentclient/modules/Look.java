package io.github.dpotentt.potentclient.modules;

import io.github.dpotentt.potentclient.modules.Node.Kind;
import org.jspecify.annotations.Nullable;

/** One thing about how the game looks that a module can change. Its value is worked out once for every picture, and read as often as needed. */
public final class Look {
	final String id;
	final Kind kind;
	private @Nullable Node node;
	/** Whose it is, to switch the right one off if it doesn't work. */
	private @Nullable Module of;
	private boolean on;
	private int color;
	private float number;

	Look(String id, Kind kind) {
		this.id = id;
		this.kind = kind;
	}

	void set(@Nullable Node node, @Nullable Module of) {
		this.node = node;
		this.of = of;
		this.on = false;
	}

	boolean isUsed() {
		return this.node != null;
	}

	/** Called before every picture. */
	void update() {
		Node formula = this.node;
		Module module = this.of;
		if (formula == null || module == null || module.hasFailed()) {
			this.on = false;
			return;
		}
		try {
			if (this.kind == Kind.COLOR) {
				this.color = formula.color();
			} else {
				this.number = formula.real();
			}
			this.on = true;
		} catch (RuntimeException e) {
			module.fail(e);
			this.on = false;
		}
	}

	/** Whether a module says something about it at the moment. */
	public boolean on() {
		return this.on;
	}

	public int color() {
		return this.color;
	}

	/** @return the colour, or the one that the game has */
	public int or(int other) {
		return this.on ? this.color : other;
	}

	public float number() {
		return this.number;
	}
}
