package io.github.dpotentt.potentclient.video;

import java.util.Arrays;

/**
 * Reads an MPEG-1 video (ISO 11172-2), picture by picture, and begins again after the last one. It is an old way to store
 * videos, but one that needs neither a library nor anybody's permission, and it is simple enough to be read by a few hundred
 * lines while the processor has nearly nothing to do.
 */
public final class Mpeg1 {
	private static final int[] ZIGZAG = {0, 1, 8, 16, 9, 2, 3, 10, 17, 24, 32, 25, 18, 11, 4, 5, 12, 19, 26, 33, 40, 48, 41, 34, 27, 20, 13, 6, 7, 14, 21, 28,
			35, 42, 49, 56, 57, 50, 43, 36, 29, 22, 15, 23, 30, 37, 44, 51, 58, 59, 52, 45, 38, 31, 39, 46, 53, 60, 61, 54, 47, 55, 62, 63};
	private static final int[] USUAL_STEPS = {8, 16, 19, 22, 26, 27, 29, 34, 16, 16, 22, 24, 27, 29, 34, 37, 19, 22, 26, 27, 29, 34, 34, 38,
			22, 22, 26, 27, 29, 34, 37, 40, 22, 26, 27, 29, 32, 35, 40, 48, 26, 27, 29, 32, 35, 40, 48, 58, 26, 27, 29, 34, 38, 46, 56, 69, 27, 29, 35, 38, 46, 56, 69, 83};
	private static final int PICTURE = 0x00;
	private static final int SEQUENCE = 0xB3;
	private static final int LAST_SLICE = 0xAF;
	private static final int WHOLE = 1;
	private static final int BETWEEN = 3;

	/** One layer of a picture: how bright it is, or one of its two colours, which have half the size. */
	private record Plane(byte[] data, int width) {
		Plane(int width, int height) {
			this(new byte[width * height], width);
		}
	}

	private record Picture(Plane[] planes) {
		Picture(int columns, int lines) {
			this(new Plane[] {new Plane(columns * 16, lines * 16), new Plane(columns * 8, lines * 8), new Plane(columns * 8, lines * 8)});
		}
	}

	/** Where the parts of a picture come from in another one, in halves of a pixel. */
	private static final class Movement {
		private boolean wholePixels;
		private int size;
		private int x;
		private int y;

		private void readHeader(Bits bits) {
			this.wholePixels = bits.flag();
			this.size = bits.read(3) - 1;
		}

		private void read(Bits bits) {
			this.x = this.next(bits, this.x);
			this.y = this.next(bits, this.y);
		}

		private int next(Bits bits, int before) {
			int steps = Codes.MOVEMENT.read(bits);
			if (steps == 0) {
				return before;
			}
			boolean back = bits.flag();
			int by = (steps - 1 << this.size) + 1 + (this.size > 0 ? bits.read(this.size) : 0);
			int range = 16 << this.size;
			int now = back ? before - by : before + by;
			return now >= range ? now - 2 * range : now < -range ? now + 2 * range : now;
		}

		private void clear() {
			this.x = 0;
			this.y = 0;
		}

		private int across() {
			return this.wholePixels ? this.x * 2 : this.x;
		}

		private int down() {
			return this.wholePixels ? this.y * 2 : this.y;
		}
	}

	private final Bits bits;
	private final int width;
	private final int height;
	private final float perSecond;
	private final int columns;
	private final int lines;
	private final int[] ownSteps = USUAL_STEPS.clone();
	private final int[] changeSteps = new int[64];

	/** The two last pictures that others are made from, and room for one in between. */
	private Picture earlier;
	private Picture later;
	private Picture between;
	private Picture shown;
	private boolean hasLater;

	private final Movement forward = new Movement();
	private final Movement backward = new Movement();
	private final int[] lastEven = new int[3];
	private final int[] block = new int[64];
	private int kind;
	private int strength;

	/** @param file a video without sound, as it is without a container around it */
	public Mpeg1(byte[] file) {
		this.bits = new Bits(file);
		if (this.bits.nextPart() != SEQUENCE) {
			throw new IllegalStateException("This isn't an MPEG-1 video");
		}
		this.width = this.bits.read(12);
		this.height = this.bits.read(12);
		this.bits.skip(4);
		int rate = this.bits.read(4);
		float[] rates = {0, 24000 / 1001f, 24, 25, 30000 / 1001f, 30, 50, 60000 / 1001f, 60};
		if (this.width == 0 || this.height == 0 || rate == 0 || rate >= rates.length) {
			throw new IllegalStateException("The video doesn't say how large or how fast it is");
		}
		this.perSecond = rates[rate];
		this.columns = this.width + 15 >> 4;
		this.lines = this.height + 15 >> 4;
		this.earlier = new Picture(this.columns, this.lines);
		this.later = new Picture(this.columns, this.lines);
		this.between = new Picture(this.columns, this.lines);
		this.bits.restart();
	}

	public int width() {
		return this.width;
	}

	public int height() {
		return this.height;
	}

	public float perSecond() {
		return this.perSecond;
	}

	/** Goes to the next picture that is to be shown. @return whether the video begins again with it */
	public boolean next() {
		boolean again = false;
		while (true) {
			int part = this.bits.nextPart();
			if (part < 0) {
				if (this.hasLater) {
					// The one that has waited is the last one.
					this.hasLater = false;
					this.shown = this.later;
					return again;
				}
				if (again) {
					throw new IllegalStateException("There is no picture in the video");
				}
				again = true;
				this.bits.restart();
			} else if (part == SEQUENCE) {
				this.readSequence();
			} else if (part == PICTURE && this.readPicture()) {
				return again;
			}
		}
	}

	private void readSequence() {
		this.bits.skip(12 + 12 + 4 + 4 + 18 + 1 + 10 + 1);
		readSteps(this.bits, this.ownSteps, USUAL_STEPS);
		readSteps(this.bits, this.changeSteps, null);
	}

	private static void readSteps(Bits bits, int[] steps, int[] usual) {
		if (bits.flag()) {
			for (int place : ZIGZAG) {
				steps[place] = bits.read(8);
			}
		} else if (usual != null) {
			System.arraycopy(usual, 0, steps, 0, 64);
		} else {
			Arrays.fill(steps, 16);
		}
	}

	/** @return whether there is one to show now. One that others are made from has to wait for those before it. */
	private boolean readPicture() {
		this.bits.skip(10);
		this.kind = this.bits.read(3);
		this.bits.skip(16);
		if (this.kind < WHOLE || this.kind > BETWEEN) {
			throw new IllegalStateException("The video has an unknown kind of picture");
		}
		if (this.kind > WHOLE) {
			this.forward.readHeader(this.bits);
		}
		if (this.kind == BETWEEN) {
			this.backward.readHeader(this.bits);
		}
		Picture target = this.between;
		boolean show = true;
		if (this.kind != BETWEEN) {
			target = this.earlier;
			this.earlier = this.later;
			this.later = target;
			show = this.hasLater;
			this.hasLater = true;
		}
		int slices = 0;
		while (slices < this.lines) {
			int part = this.bits.nextPart();
			if (part <= PICTURE || part > LAST_SLICE) {
				throw new IllegalStateException("A picture of the video isn't complete");
			}
			slices = this.readSlice(target, part - 1);
		}
		this.shown = this.kind == BETWEEN ? target : this.earlier;
		return show;
	}

	/** @return how many lines of blocks are complete after it */
	private int readSlice(Picture target, int line) {
		Bits bits = this.bits;
		this.strength = bits.read(5);
		while (bits.flag()) {
			bits.skip(8);
		}
		this.forgetEven();
		this.forward.clear();
		this.backward.clear();
		int at = line * this.columns - 1;
		int all = this.columns * this.lines;
		boolean first = true;
		int before = 0;
		do {
			int step = 1;
			int code = Codes.STEP.read(bits);
			while (code >= Codes.ESCAPE) {
				step += code == Codes.ESCAPE ? 33 : 0;
				code = Codes.STEP.read(bits);
			}
			step += code;
			if (!first && step > 1) {
				// Those in between are as they were, or moved like the one before.
				this.forgetEven();
				if (this.kind != BETWEEN) {
					this.forward.clear();
				}
				for (int i = 1; i < step && at + i < all; i++) {
					this.move(target, at + i, this.kind == BETWEEN ? before : Codes.FORWARD);
				}
			}
			at += step;
			if (at >= all) {
				throw new IllegalStateException("The video is damaged");
			}
			first = false;
			before = this.readBlock(target, at);
		} while (bits.peek(23) != 0);
		return (at + 1) / this.columns;
	}

	private void forgetEven() {
		Arrays.fill(this.lastEven, 128);
	}

	/** @return where it came from, for those after it that say nothing */
	private int readBlock(Picture target, int at) {
		Bits bits = this.bits;
		int has = Codes.KINDS[this.kind - 1].read(bits);
		if ((has & Codes.QUANT) != 0) {
			this.strength = bits.read(5);
		}
		boolean own = (has & Codes.INTRA) != 0;
		if (own) {
			this.forward.clear();
			this.backward.clear();
		} else {
			this.forgetEven();
			if ((has & Codes.FORWARD) != 0) {
				this.forward.read(bits);
			} else if (this.kind != BETWEEN) {
				this.forward.clear();
				has |= Codes.FORWARD;
			}
			if ((has & Codes.BACKWARD) != 0) {
				this.backward.read(bits);
			}
			this.move(target, at, has);
		}
		int parts = own ? 63 : (has & Codes.PATTERN) != 0 ? Codes.PATTERNS.read(bits) : 0;
		int column = at % this.columns;
		int line = at / this.columns;
		for (int i = 0; i < 6; i++) {
			if ((parts & 32 >> i) == 0) {
				continue;
			}
			Plane plane = target.planes[Math.max(0, i - 3)];
			int start = i < 4 ? (line * 16 + (i >> 1) * 8) * plane.width + column * 16 + (i & 1) * 8 : line * 8 * plane.width + column * 8;
			this.readPart(Math.max(0, i - 3), own);
			Waves.add(this.block, plane.data, start, plane.width, own);
		}
		return has & (Codes.FORWARD | Codes.BACKWARD);
	}

	/** Reads 8x8 values: how strong waves of different lengths are. */
	private void readPart(int layer, boolean own) {
		Bits bits = this.bits;
		int[] block = this.block;
		int at = 0;
		int[] steps = this.changeSteps;
		if (own) {
			steps = this.ownSteps;
			int size = (layer == 0 ? Codes.BRIGHTNESS_SIZE : Codes.COLOR_SIZE).read(bits);
			if (size > 0) {
				int by = bits.read(size);
				this.lastEven[layer] += by >> size - 1 != 0 ? by : by - (1 << size) + 1;
			}
			block[0] = this.lastEven[layer] * 8;
			at = 1;
		}
		boolean first = !own;
		while (true) {
			int zeros;
			int value;
			boolean negative;
			if (first && bits.peek(1) == 1) {
				// Nothing can end before it has begun, so the shortest code means something else here.
				bits.skip(1);
				zeros = 0;
				value = 1;
				negative = bits.flag();
			} else {
				int code = Codes.COEFFICIENTS.read(bits);
				if (code == Codes.END) {
					return;
				}
				if (code == Codes.ESCAPE) {
					zeros = bits.read(6);
					value = (byte) bits.read(8);
					if (value == 0) {
						value = bits.read(8);
					} else if (value == -128) {
						value = bits.read(8) - 256;
					}
					negative = value < 0;
					value = Math.abs(value);
				} else {
					zeros = code >> 8;
					value = code & 0xFF;
					negative = bits.flag();
				}
			}
			first = false;
			at += zeros;
			if (at > 63) {
				throw new IllegalStateException("The video is damaged");
			}
			int place = ZIGZAG[at++];
			value = (own ? 2 * value : 2 * value + 1) * this.strength * steps[place] >> 4;
			// Always an odd one, so that small mistakes don't add up.
			value = Math.min(value - 1 | 1, 2047);
			block[place] = negative ? -value : value;
		}
	}

	private void move(Picture target, int at, int from) {
		boolean both = (from & Codes.FORWARD) != 0 && (from & Codes.BACKWARD) != 0;
		// While a picture is made that others are made from, it already is the later one.
		if ((from & Codes.FORWARD) != 0) {
			this.move(target, this.earlier, at, this.forward, false);
		}
		if ((from & Codes.BACKWARD) != 0) {
			this.move(target, this.later, at, this.backward, both);
		}
	}

	private void move(Picture target, Picture source, int at, Movement movement, boolean mix) {
		int column = at % this.columns;
		int line = at / this.columns;
		int x = movement.across();
		int y = movement.down();
		copy(source.planes[0], target.planes[0], column * 16, line * 16, x, y, 16, mix);
		copy(source.planes[1], target.planes[1], column * 8, line * 8, x / 2, y / 2, 8, mix);
		copy(source.planes[2], target.planes[2], column * 8, line * 8, x / 2, y / 2, 8, mix);
	}

	/** @param mix with what is there already, half of each */
	private static void copy(Plane source, Plane target, int left, int top, int x, int y, int size, boolean mix) {
		int width = source.width;
		byte[] from = source.data;
		byte[] to = target.data;
		int start = top * width + left;
		int read = start + (y >> 1) * width + (x >> 1);
		int across = x & 1;
		int down = (y & 1) * width;
		if (read < 0 || read + (size - 1) * width + size - 1 + across + down >= from.length) {
			throw new IllegalStateException("The video is damaged");
		}
		for (int line = 0; line < size; line++, read += width, start += width) {
			if (across == 0 && down == 0) {
				if (mix) {
					for (int i = 0; i < size; i++) {
						to[start + i] = (byte) ((to[start + i] & 0xFF) + (from[read + i] & 0xFF) + 1 >> 1);
					}
				} else {
					System.arraycopy(from, read, to, start, size);
				}
			} else if (across == 0 || down == 0) {
				int other = across + down;
				for (int i = 0; i < size; i++) {
					int value = (from[read + i] & 0xFF) + (from[read + i + other] & 0xFF) + 1 >> 1;
					to[start + i] = (byte) (mix ? (to[start + i] & 0xFF) + value + 1 >> 1 : value);
				}
			} else {
				for (int i = 0; i < size; i++) {
					int value = (from[read + i] & 0xFF) + (from[read + i + 1] & 0xFF) + (from[read + i + down] & 0xFF) + (from[read + i + down + 1] & 0xFF) + 2 >> 2;
					to[start + i] = (byte) (mix ? (to[start + i] & 0xFF) + value + 1 >> 1 : value);
				}
			}
		}
	}

	/**
	 * One line of the picture that is shown.
	 *
	 * @param target gets red in the lowest byte, then green, blue and what is always opaque
	 */
	public void readLine(int line, int[] target) {
		Plane[] planes = this.shown.planes;
		byte[] bright = planes[0].data;
		byte[] blues = planes[1].data;
		byte[] reds = planes[2].data;
		int at = line * planes[0].width;
		int color = (line >> 1) * planes[1].width;
		// Two pixels share their colour. The numbers are those of BT.709, as videos of this size have it.
		for (int x = 0; x < this.width; x += 2) {
			int blue = (blues[color] & 0xFF) - 128;
			int red = (reds[color++] & 0xFF) - 128;
			int toRed = 117489 * red - 16 * 76309 + 32768;
			int toGreen = -13975 * blue - 34925 * red - 16 * 76309 + 32768;
			int toBlue = 138438 * blue - 16 * 76309 + 32768;
			int y = 76309 * (bright[at++] & 0xFF);
			target[x] = 0xFF000000 | limit(y + toBlue >> 16) << 16 | limit(y + toGreen >> 16) << 8 | limit(y + toRed >> 16);
			if (x + 1 < this.width) {
				y = 76309 * (bright[at++] & 0xFF);
				target[x + 1] = 0xFF000000 | limit(y + toBlue >> 16) << 16 | limit(y + toGreen >> 16) << 8 | limit(y + toRed >> 16);
			}
		}
	}

	private static int limit(int value) {
		return Math.max(0, Math.min(255, value));
	}
}
