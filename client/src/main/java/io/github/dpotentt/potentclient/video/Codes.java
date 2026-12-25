package io.github.dpotentt.potentclient.video;

/** The codes of different lengths that an MPEG-1 video is written in (ISO 11172-2, annex B). A frequent value has a short one. */
final class Codes {
	static final int ESCAPE = 0xFFF0;
	static final int END = 0xFFF1;
	static final int STUFFING = 0xFFF2;

	private final int longest;
	/** For everything that can follow: the value, and in the lower byte how long its code is. */
	private final int[] table;

	private Codes(int longest) {
		this.longest = longest;
		this.table = new int[1 << longest];
	}

	private Codes with(int value, int code, int length) {
		int free = this.longest - length;
		for (int i = code << free; i < code + 1 << free; i++) {
			if (this.table[i] != 0) {
				throw new IllegalStateException("Two codes begin alike");
			}
			this.table[i] = value << 8 | length;
		}
		return this;
	}

	/** @param codes a code and its length for each value, beginning with 0 */
	private static Codes of(int longest, int... codes) {
		Codes all = new Codes(longest);
		for (int i = 0; i < codes.length; i += 2) {
			all.with(i / 2, codes[i], codes[i + 1]);
		}
		return all;
	}

	int read(Bits bits) {
		int entry = this.table[bits.peek(this.longest)];
		if (entry == 0) {
			throw new IllegalStateException("The video is damaged");
		}
		bits.skip(entry & 0xFF);
		return entry >>> 8;
	}

	/** How many blocks further the next one is, less one. */
	static final Codes STEP = of(11, 1, 1, 3, 3, 2, 3, 3, 4, 2, 4, 3, 5, 2, 5, 7, 7, 6, 7, 11, 8, 10, 8, 9, 8, 8, 8, 7, 8, 6, 8, 23, 10, 22, 10, 21, 10, 20, 10,
			19, 10, 18, 10, 35, 11, 34, 11, 33, 11, 32, 11, 31, 11, 30, 11, 29, 11, 28, 11, 27, 11, 26, 11, 25, 11, 24, 11)
			.with(ESCAPE, 8, 11).with(STUFFING, 15, 11);

	/** What a block has: a picture of its own, a pattern, movement from the next and the last picture, another strength. */
	static final int INTRA = 1;
	static final int PATTERN = 2;
	static final int BACKWARD = 4;
	static final int FORWARD = 8;
	static final int QUANT = 16;
	static final Codes[] KINDS = {
			new Codes(2).with(INTRA, 1, 1).with(INTRA | QUANT, 1, 2),
			new Codes(6).with(FORWARD | PATTERN, 1, 1).with(PATTERN, 1, 2).with(FORWARD, 1, 3).with(INTRA, 3, 5).with(FORWARD | PATTERN | QUANT, 2, 5)
					.with(PATTERN | QUANT, 1, 5).with(INTRA | QUANT, 1, 6),
			new Codes(6).with(FORWARD | BACKWARD, 2, 2).with(FORWARD | BACKWARD | PATTERN, 3, 2).with(BACKWARD, 2, 3).with(BACKWARD | PATTERN, 3, 3)
					.with(FORWARD, 2, 4).with(FORWARD | PATTERN, 3, 4).with(INTRA, 3, 5).with(FORWARD | BACKWARD | PATTERN | QUANT, 2, 5)
					.with(FORWARD | PATTERN | QUANT, 3, 6).with(BACKWARD | PATTERN | QUANT, 2, 6).with(INTRA | QUANT, 1, 6)
	};

	/** Which of the six parts of a block have something new. */
	static final Codes PATTERNS = of(9, 1, 9, 11, 5, 9, 5, 13, 6, 13, 4, 23, 7, 19, 7, 31, 8, 12, 4, 22, 7, 18, 7, 30, 8, 19, 5, 27, 8, 23, 8, 19, 8,
			11, 4, 21, 7, 17, 7, 29, 8, 17, 5, 25, 8, 21, 8, 17, 8, 15, 6, 15, 8, 13, 8, 3, 9, 15, 5, 11, 8, 7, 8, 7, 9,
			10, 4, 20, 7, 16, 7, 28, 8, 14, 6, 14, 8, 12, 8, 2, 9, 16, 5, 24, 8, 20, 8, 16, 8, 14, 5, 10, 8, 6, 8, 6, 9,
			18, 5, 26, 8, 22, 8, 18, 8, 13, 5, 9, 8, 5, 8, 5, 9, 12, 5, 8, 8, 4, 8, 4, 9, 7, 3, 10, 5, 8, 5, 12, 6);

	/** Without the bit for the direction that follows. */
	static final Codes MOVEMENT = of(10, 1, 1, 1, 2, 1, 3, 1, 4, 3, 6, 5, 7, 4, 7, 3, 7, 11, 9, 10, 9, 9, 9, 17, 10, 16, 10, 15, 10, 14, 10, 13, 10, 12, 10);

	static final Codes BRIGHTNESS_SIZE = of(9, 4, 3, 0, 2, 1, 2, 5, 3, 6, 3, 14, 4, 30, 5, 62, 6, 126, 7, 254, 8, 510, 9, 511, 9);
	static final Codes COLOR_SIZE = of(10, 0, 2, 1, 2, 2, 2, 6, 3, 14, 4, 30, 5, 62, 6, 126, 7, 254, 8, 510, 9, 1022, 10, 1023, 10);

	/** For each number of zeros, the codes of the values 1, 2, … that follow them. */
	private static final int[][] RUNS = {
			{3, 2, 4, 4, 5, 5, 6, 7, 38, 8, 33, 8, 10, 10, 29, 12, 24, 12, 19, 12, 16, 12, 26, 13, 25, 13, 24, 13, 23, 13, 31, 14, 30, 14, 29, 14, 28, 14,
					27, 14, 26, 14, 25, 14, 24, 14, 23, 14, 22, 14, 21, 14, 20, 14, 19, 14, 18, 14, 17, 14, 16, 14, 24, 15, 23, 15, 22, 15, 21, 15, 20, 15,
					19, 15, 18, 15, 17, 15, 16, 15},
			{3, 3, 6, 6, 37, 8, 12, 10, 27, 12, 22, 13, 21, 13, 31, 15, 30, 15, 29, 15, 28, 15, 27, 15, 26, 15, 25, 15, 19, 16, 18, 16, 17, 16, 16, 16},
			{5, 4, 4, 7, 11, 10, 20, 12, 20, 13}, {7, 5, 36, 8, 28, 12, 19, 13}, {6, 5, 15, 10, 18, 12}, {7, 6, 9, 10, 18, 13}, {5, 6, 30, 12, 20, 16},
			{4, 6, 21, 12}, {7, 7, 17, 12}, {5, 7, 17, 13}, {39, 8, 16, 13}, {35, 8, 26, 16}, {34, 8, 25, 16}, {32, 8, 24, 16}, {14, 10, 23, 16},
			{13, 10, 22, 16}, {8, 10, 21, 16}, {31, 12}, {26, 12}, {25, 12}, {23, 12}, {22, 12}, {31, 13}, {30, 13}, {29, 13}, {28, 13}, {27, 13},
			{31, 16}, {30, 16}, {29, 16}, {28, 16}, {27, 16}
	};
	/** Zeros in the upper byte, and the value after them in the lower one. */
	static final Codes COEFFICIENTS = coefficients();

	private static Codes coefficients() {
		Codes all = new Codes(16).with(ESCAPE, 1, 6).with(END, 2, 2);
		for (int zeros = 0; zeros < RUNS.length; zeros++) {
			int[] codes = RUNS[zeros];
			for (int i = 0; i < codes.length; i += 2) {
				all.with(zeros << 8 | i / 2 + 1, codes[i], codes[i + 1]);
			}
		}
		return all;
	}
}
