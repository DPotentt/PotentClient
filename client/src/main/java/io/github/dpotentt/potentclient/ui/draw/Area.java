package io.github.dpotentt.potentclient.ui.draw;

/** A rectangle in real pixels. */
record Area(int left, int top, int right, int bottom) {
	int width() {
		return this.right - this.left;
	}

	int height() {
		return this.bottom - this.top;
	}

	/** @return 0 at the left edge and 1 at the right one */
	float across(int x) {
		return (float) (x - this.left) / this.width();
	}

	float down(int y) {
		return (float) (y - this.top) / this.height();
	}

	Area move(int x, int y) {
		return new Area(this.left + x, this.top + y, this.right + x, this.bottom + y);
	}

	Area grow(int by) {
		return new Area(this.left - by, this.top - by, this.right + by, this.bottom + by);
	}
}
