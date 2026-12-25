package io.github.dpotentt.potentclient.video;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.nio.ByteOrder;
import java.util.Arrays;

/** Reads a file bit by bit. */
final class Bits {
	private static final VarHandle EIGHT = MethodHandles.byteArrayViewVarHandle(long[].class, ByteOrder.BIG_ENDIAN);

	private final byte[] data;
	private final int end;
	private int at;

	Bits(byte[] data) {
		// Some nothing behind it, so that looking ahead never leaves it.
		this.data = Arrays.copyOf(data, data.length + 16);
		this.end = data.length;
	}

	/** @param count up to 32 */
	int peek(int count) {
		return (int) ((long) EIGHT.get(this.data, this.at >>> 3) << (this.at & 7) >>> 64 - count);
	}

	void skip(int count) {
		this.at += count;
		if (this.at >>> 3 > this.end) {
			throw new IllegalStateException("The video ends too early");
		}
	}

	int read(int count) {
		int value = this.peek(count);
		this.skip(count);
		return value;
	}

	boolean flag() {
		return this.read(1) != 0;
	}

	void restart() {
		this.at = 0;
	}

	/** Goes to what comes after the next three bytes 0, 0, 1. @return the byte that says what follows, or -1 at the end */
	int nextPart() {
		for (int i = this.at + 7 >>> 3; i + 3 < this.end; i++) {
			if (this.data[i] == 0 && this.data[i + 1] == 0 && this.data[i + 2] == 1) {
				this.at = i + 4 << 3;
				return this.data[i + 3] & 0xFF;
			}
		}
		return -1;
	}
}
