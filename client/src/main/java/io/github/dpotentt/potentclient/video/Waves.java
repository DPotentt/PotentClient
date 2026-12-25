package io.github.dpotentt.potentclient.video;

import java.util.Arrays;

/** Makes 8x8 pixels out of waves (the inverse discrete cosine transform, with the steps of Loeffler, Ligtenberg and Moschytz). */
final class Waves {
	private static final int BITS = 13;
	private static final int EXTRA = 2;

	private Waves() {
	}

	/**
	 * @param block is empty afterwards
	 * @param own   whether these are the pixels, and not what changes about those that are there
	 */
	static void add(int[] block, byte[] target, int start, int width, boolean own) {
		boolean flat = true;
		for (int i = 1; i < 64 && flat; i++) {
			flat = block[i] == 0;
		}
		if (flat) {
			Arrays.fill(block, block[0] + 4 >> 3);
		} else {
			for (int i = 0; i < 8; i++) {
				turn(block, i, 8, BITS - EXTRA);
			}
			for (int i = 0; i < 64; i += 8) {
				turn(block, i, 1, BITS + EXTRA + 3);
			}
		}
		int at = 0;
		for (int line = 0; line < 8; line++, start += width) {
			for (int i = start; i < start + 8; i++) {
				int value = own ? block[at++] : block[at++] + (target[i] & 0xFF);
				target[i] = (byte) Math.max(0, Math.min(255, value));
			}
		}
		Arrays.fill(block, 0);
	}

	private static void turn(int[] block, int at, int step, int shift) {
		int v0 = block[at];
		int v1 = block[at + step];
		int v2 = block[at + 2 * step];
		int v3 = block[at + 3 * step];
		int v4 = block[at + 4 * step];
		int v5 = block[at + 5 * step];
		int v6 = block[at + 6 * step];
		int v7 = block[at + 7 * step];

		int middle = (v2 + v6) * 4433;
		int low = middle - v6 * 15137;
		int high = middle + v2 * 6270;
		int sum = v0 + v4 << BITS;
		int difference = v0 - v4 << BITS;
		int round = 1 << shift - 1;
		int even0 = sum + high + round;
		int even3 = sum - high + round;
		int even1 = difference + low + round;
		int even2 = difference - low + round;

		int z1 = (v7 + v1) * -7373;
		int z2 = (v5 + v3) * -20995;
		int z3 = v7 + v3;
		int z4 = v5 + v1;
		int z5 = (z3 + z4) * 9633;
		z3 = z3 * -16069 + z5;
		z4 = z4 * -3196 + z5;
		int odd0 = v7 * 2446 + z1 + z3;
		int odd1 = v5 * 16819 + z2 + z4;
		int odd2 = v3 * 25172 + z2 + z3;
		int odd3 = v1 * 12299 + z1 + z4;

		block[at] = even0 + odd3 >> shift;
		block[at + 7 * step] = even0 - odd3 >> shift;
		block[at + step] = even1 + odd2 >> shift;
		block[at + 6 * step] = even1 - odd2 >> shift;
		block[at + 2 * step] = even2 + odd1 >> shift;
		block[at + 5 * step] = even2 - odd1 >> shift;
		block[at + 3 * step] = even3 + odd0 >> shift;
		block[at + 4 * step] = even3 - odd0 >> shift;
	}
}
