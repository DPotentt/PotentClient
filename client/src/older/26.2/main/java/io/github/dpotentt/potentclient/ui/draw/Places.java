package io.github.dpotentt.potentclient.ui.draw;

import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Finds room for one shape after the other in a large picture. They stand side by side as on shelves, each one on the shelf that fits best.
 * Newer versions of the game have something like this themselves.
 */
final class Places {
	private final int size;
	private final List<Shelf> shelves = new ArrayList<>();
	/** Where the next shelf begins. */
	private int end;

	record Place(int x, int y) {
	}

	private static final class Shelf {
		final int y, height;
		int end;

		Shelf(int y, int height) {
			this.y = y;
			this.height = height;
		}
	}

	Places(int size) {
		this.size = size;
	}

	/** @return null if there is no more room */
	@Nullable Place insert(int width, int height) {
		if (width > this.size) {
			return null;
		}
		Shelf best = null;
		for (Shelf shelf : this.shelves) {
			if (shelf.height >= height && shelf.end + width <= this.size && (best == null || shelf.height < best.height)) {
				best = shelf;
			}
		}
		boolean hasRoom = this.end + height <= this.size;
		// A shelf that is much too high is better kept for something else.
		if (hasRoom && (best == null || best.height > height + height / 4 + 1)) {
			best = new Shelf(this.end, height);
			this.end += height;
			this.shelves.add(best);
		}
		if (best == null) {
			return null;
		}
		Place place = new Place(best.end, best.y);
		best.end += width;
		return place;
	}
}
