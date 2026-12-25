package io.github.dpotentt.potentclient.modules;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import io.github.dpotentt.potentclient.PotentClient;
import io.github.dpotentt.potentclient.modules.Node.Kind;
import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.util.Util;
import org.jspecify.annotations.Nullable;

/** One module that runs. It is only a list of the pieces that we have built: there is no code in it that could do anything else. */
final class Module implements Formula.Scope {
	/** Raised, here and in shared/src/modules, when an older reader would misunderstand a module. */
	static final int FORMAT = 1;
	/** Shapes and actions for one picture or one tick. More would cost frames. */
	private static final int MOST = 3000;
	/** Sounds, messages and the like in one second. */
	private static final int MOST_DONE = 40;
	private static final int MOST_WAITING = 200;

	private final String id;
	private final String name;
	private final long started = Util.getMillis();
	private final Map<String, Var> options = new HashMap<>();
	private final Map<String, Var> vars = new HashMap<>();
	private final Map<String, Node> looks = new HashMap<>();
	private final Map<String, Node> settings = new HashMap<>();
	private final List<ModuleItem> hud = new ArrayList<>();
	private final Shape screen;
	private final List<On> events = new ArrayList<>();
	private final List<Later> waiting = new ArrayList<>();
	private final List<Flash> flashes = new ArrayList<>();
	private int spent;
	private int done;
	private long doneSince;
	private boolean failed;

	private record Later(Action.Row row, int from, long at) {
	}

	private record Flash(int color, long from, double seconds) {
	}

	/** @param key only for a pressed key */
	private record On(String event, Node needed, Action.Row row, Node every, InputConstants.@Nullable Key key, boolean[] before, long[] last) {
	}

	/** @param file the module, and values what the player has chosen for its options */
	Module(String id, JsonObject file, JsonObject values) {
		this.id = id;
		if (file.get("format").getAsInt() != FORMAT) {
			throw new ModuleException("it is for another release of Potent Client");
		}
		this.name = file.get("name").getAsString();
		Read whole = new Read(file, this, this);
		for (JsonElement one : whole.list("options")) {
			Read option = whole.other(one);
			this.options.put(option.word("id", ""), option(option, values));
		}
		if (file.get("vars") instanceof JsonObject vars) {
			// One after the other, so that each can use those before it.
			for (Map.Entry<String, JsonElement> var : vars.entrySet()) {
				Node start = Formula.read(var.getValue(), this);
				Var made = new Var(start.kind);
				made.set(start);
				this.vars.put(var.getKey(), made);
			}
		}
		if (file.get("looks") instanceof JsonObject looks) {
			looks.entrySet().forEach(look -> this.looks.put(look.getKey(), Formula.read(look.getValue(), this, Looks.find(look.getKey()).kind)));
		}
		if (file.get("settings") instanceof JsonObject settings) {
			settings.entrySet().forEach(setting -> this.settings.put(setting.getKey(),
					Formula.read(setting.getValue(), this, Modules.setting(setting.getKey()).kind)));
		}
		for (JsonElement one : whole.list("hud")) {
			this.hud.add(new ModuleItem(this, whole.other(one), this.hud.size()));
		}
		this.screen = Shape.all(whole, whole.list("screen"));
		for (JsonElement one : whole.list("on")) {
			Read on = whole.other(one);
			String event = on.word("event", "");
			this.events.add(new On(event, on.bool("if", true), Action.all(on, on.list("do")), on.number("seconds", 1),
					event.equals("key") ? Keys.find(on.word("key", "")) : null, new boolean[1], new long[1]));
		}
	}

	private static Var option(Read option, JsonObject values) {
		String type = option.word("type", "");
		Var made = new Var(switch (type) {
			case "color" -> Kind.COLOR;
			case "number" -> Kind.NUMBER;
			case "switch" -> Kind.BOOL;
			case "text", "choice" -> Kind.TEXT;
			default -> throw new ModuleException("there is no kind of option called " + type);
		});
		JsonElement chosen = values.get(option.word("id", ""));
		JsonElement value = chosen == null ? option.from().get("start") : chosen;
		made.set(switch (made.kind) {
			case COLOR -> Node.constant(Kind.COLOR, Formula.color(value.getAsString()));
			case NUMBER -> Node.constant(Kind.NUMBER, value.getAsDouble());
			case BOOL -> Node.constant(Kind.BOOL, value.getAsBoolean() ? 1 : 0);
			case TEXT -> Node.text(value::getAsString);
		});
		return made;
	}

	@Override
	public @Nullable Node find(String asked) {
		if (asked.equals("time")) {
			return Node.number(() -> (Util.getMillis() - this.started) / 1000.0);
		}
		Var own = this.vars.containsKey(asked) ? this.vars.get(asked) : this.options.get(asked);
		return own == null ? Values.find(asked) : own.node;
	}

	Var var(String asked) {
		Var var = this.vars.get(asked);
		if (var == null) {
			throw new ModuleException("there is no var " + asked);
		}
		return var;
	}

	String id() {
		return this.id;
	}

	String name() {
		return this.name;
	}

	Map<String, Node> looks() {
		return this.looks;
	}

	Map<String, Node> settings() {
		return this.settings;
	}

	List<ModuleItem> hud() {
		return this.hud;
	}

	boolean hasFailed() {
		return this.failed;
	}

	/** It is off from now on, and the game goes on. */
	void fail(Throwable e) {
		if (!this.failed) {
			this.failed = true;
			PotentClient.LOG.error("The module {} doesn't work, so it is off: {}", this.name, e.toString(), e instanceof ModuleException ? null : e);
		}
	}

	/** Everything that a module does counts. */
	void spend() {
		if (++this.spent > MOST) {
			throw new ModuleException("it does too much at once");
		}
	}

	/** Whether it may play a sound or show something once more. If it does that all the time, some are left out. */
	boolean mayDo() {
		long now = Util.getMillis();
		if (now - this.doneSince > 1000) {
			this.doneSince = now;
			this.done = 0;
		}
		return ++this.done <= MOST_DONE;
	}

	void later(Action.Row row, int from, double seconds) {
		if (this.waiting.size() < MOST_WAITING) {
			this.waiting.add(new Later(row, from, Util.getMillis() + (long) (Math.clamp(seconds, 0, 3600) * 1000)));
		}
	}

	void flash(int color, double seconds) {
		if (this.flashes.size() > 8) {
			this.flashes.removeFirst();
		}
		this.flashes.add(new Flash(color, Util.getMillis(), seconds));
	}

	private void safely(Runnable work) {
		if (this.failed) {
			return;
		}
		this.spent = 0;
		try {
			work.run();
		} catch (RuntimeException | LinkageError | StackOverflowError e) {
			this.fail(e);
		}
	}

	void happened(String event) {
		this.safely(() -> {
			for (On on : this.events) {
				if (on.event.equals(event) && on.needed.on()) {
					on.row.run();
				}
			}
		});
	}

	void pressed(InputConstants.Key key) {
		this.safely(() -> {
			for (On on : this.events) {
				if (key.equals(on.key) && on.needed.on()) {
					on.row.run();
				}
			}
		});
	}

	/** Called 20 times a second while there is a world. */
	void tick() {
		this.safely(() -> {
			long now = Util.getMillis();
			for (Later later : List.copyOf(this.waiting)) {
				if (later.at <= now) {
					this.waiting.remove(later);
					later.row.run(later.from);
				}
			}
			for (On on : this.events) {
				if (on.event.equals("when")) {
					boolean is = on.needed.on();
					if (is && !on.before[0]) {
						on.row.run();
					}
					on.before[0] = is;
				} else if (on.event.equals("every") && now - on.last[0] >= Math.max(0.05, on.every.number()) * 1000 - 5 && on.needed.on()) {
					on.last[0] = now;
					on.row.run();
				}
			}
		});
	}

	/** What it draws over the whole screen. */
	void draw(Canvas canvas, float width, float height) {
		Canvas.Mark before = canvas.mark();
		this.safely(() -> {
			long now = Util.getMillis();
			this.flashes.removeIf(flash -> now - flash.from > flash.seconds * 1000);
			for (Flash flash : this.flashes) {
				canvas.fill(0, 0, width, height, Palette.fade(flash.color, 1 - (float) ((now - flash.from) / (flash.seconds * 1000))));
			}
			this.screen.draw(canvas, width, height);
		});
		canvas.backTo(before);
	}

	/** @param work something for one of its elements */
	void element(Runnable work) {
		this.safely(work);
	}
}
