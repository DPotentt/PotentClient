package io.github.dpotentt.potentclient.ui.editor;

import io.github.dpotentt.potentclient.hud.HudLayout;
import io.github.dpotentt.potentclient.hud.SavedElement;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import net.minecraft.util.Util;
import org.jspecify.annotations.Nullable;

/** What the player has done in the editor, to take it back. */
final class History {
	private static final int LONGEST = 100;
	/** Small steps that follow each other this quickly are taken back together. */
	private static final int TOGETHER = 1000;

	private final HudLayout layout;
	private final Deque<Map<String, SavedElement>> before = new ArrayDeque<>();
	private final Deque<Map<String, SavedElement>> after = new ArrayDeque<>();
	private @Nullable String last;
	private long lastTime;

	History(HudLayout layout) {
		this.layout = layout;
	}

	/** Call this before a change. @param what is the same for steps that belong together */
	void remember(String what) {
		long now = Util.getMillis();
		if (!what.equals(this.last) || now - this.lastTime > TOGETHER) {
			this.before.push(this.layout.remember());
			this.after.clear();
			if (this.before.size() > LONGEST) {
				this.before.removeLast();
			}
		}
		this.last = what;
		this.lastTime = now;
	}

	boolean canUndo() {
		return !this.before.isEmpty();
	}

	boolean canRedo() {
		return !this.after.isEmpty();
	}

	void undo() {
		this.go(this.before, this.after);
	}

	void redo() {
		this.go(this.after, this.before);
	}

	private void go(Deque<Map<String, SavedElement>> from, Deque<Map<String, SavedElement>> to) {
		if (!from.isEmpty()) {
			to.push(this.layout.remember());
			this.layout.restore(from.pop());
			this.last = null;
		}
	}
}
