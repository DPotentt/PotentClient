package io.github.dpotentt.potentclient.ui.editor;

import java.util.List;

/**
 * Finds a place close by where an element lines up with the screen or with another element. It looks at one
 * direction at a time: from left to right, or from top to bottom.
 */
final class Snapping {
	/** To the edge of the screen. */
	static final float MARGIN = 4;
	/** Between two elements next to each other. */
	static final float GAP = 2;

	/** What another element takes up. */
	record Span(float start, float end) {
	}

	/** @param line where things line up, or not a number if the element stays where it was */
	record Place(float start, float line) {
	}

	private final float start;
	private float closest;
	private Place place;

	private Snapping(float start, float reach) {
		this.start = start;
		this.closest = reach;
		this.place = new Place(start, Float.NaN);
	}

	/** @param reach how far away the place may be */
	static Place find(float start, float size, float screen, float reach, List<Span> others) {
		Snapping snapping = new Snapping(start, reach);
		snapping.offer((screen - size) / 2, screen / 2);
		snapping.offer(MARGIN, MARGIN);
		snapping.offer(screen - MARGIN - size, screen - MARGIN);
		snapping.offer(0, 0);
		snapping.offer(screen - size, screen);
		for (Span other : others) {
			snapping.offer(other.start, other.start);
			snapping.offer(other.end - size, other.end);
			snapping.offer((other.start + other.end - size) / 2, (other.start + other.end) / 2);
			snapping.offer(other.end + GAP, other.end + GAP);
			snapping.offer(other.start - GAP - size, other.start - GAP);
		}
		return snapping.place;
	}

	private void offer(float wanted, float line) {
		float away = Math.abs(wanted - this.start);
		if (away < this.closest) {
			this.closest = away;
			this.place = new Place(wanted, line);
		}
	}
}
