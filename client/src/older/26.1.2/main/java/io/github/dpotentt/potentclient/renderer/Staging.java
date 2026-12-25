package io.github.dpotentt.potentclient.renderer;

import com.mojang.blaze3d.buffers.GpuBuffer;
import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import org.lwjgl.system.MemoryUtil;

/**
 * Memory where things wait until the graphics card copies them to their place. It is cut from big blocks, which are used again when the
 * graphics card is done with them.
 */
final class Staging {
	private static final long BLOCK_SIZE = 512 * 1024;
	/** So many blocks are kept for later. */
	private static final int SPARE = 16;

	/** @param memory where the processor sees the contents */
	record Place(long buffer, long offset, long memory) {
	}

	private record Block(long handle, long memory, long size) {
	}

	private record Used(long submission, List<Block> blocks) {
	}

	private final WgpuDevice device;
	private final ArrayDeque<Block> spare = new ArrayDeque<>();
	private final ArrayDeque<Used> used = new ArrayDeque<>();
	private List<Block> filled = new ArrayList<>();
	private Block block = new Block(0, 0, 0);
	private long end;

	Staging(WgpuDevice device) {
		this.device = device;
	}

	Place allocate(long size, int alignment) {
		if (size > BLOCK_SIZE / 2) {
			// It gets one of its own.
			Block own = this.create(size);
			this.filled.add(own);
			return new Place(own.handle, 0, own.memory);
		}
		long start = (this.end + alignment - 1) / alignment * alignment;
		if (start + size > this.block.size) {
			this.block = this.spare.isEmpty() ? this.create(BLOCK_SIZE) : this.spare.pop();
			this.filled.add(this.block);
			start = 0;
		}
		this.end = start + size;
		return new Place(this.block.handle, start, this.block.memory + start);
	}

	private Block create(long size) {
		return this.device.allocate("Staging", GpuBuffer.USAGE_MAP_WRITE | GpuBuffer.USAGE_COPY_SRC, size, Block::new);
	}

	Place upload(ByteBuffer data, int alignment) {
		Place place = this.allocate(data.remaining(), alignment);
		MemoryUtil.memCopy(MemoryUtil.memAddress(data), place.memory, data.remaining());
		return place;
	}

	/** Everything that was handed out so far belongs to this submission. */
	void endSubmission(long submission) {
		this.used.add(new Used(submission, this.filled));
		this.filled = new ArrayList<>();
		this.block = new Block(0, 0, 0);
		this.end = 0;
	}

	/** @param completed the last submission that the graphics card is done with */
	void reuse(long completed) {
		while (!this.used.isEmpty() && this.used.getFirst().submission <= completed) {
			for (Block done : this.used.removeFirst().blocks) {
				if (done.size == BLOCK_SIZE && this.spare.size() < SPARE) {
					this.spare.push(done);
				} else {
					this.device.destroyLater(Command.DESTROY_BUFFER, done.handle);
				}
			}
		}
	}
}
