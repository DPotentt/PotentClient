//? file >=26.2
package io.github.dpotentt.potentclient.renderer;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.buffers.TransientMemory;
import com.mojang.renderpearl.backend.util.TransientBlockAllocator;
import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.stream.IntStream;
import net.minecraft.util.Mth;
import org.lwjgl.system.MemoryUtil;

/**
 * Memory for things that are only needed for one submission, like the positions of the letters in this frame. It is
 * cut from big blocks, which are used again when the graphics card is done with them.
 */
final class WgpuTransientMemory implements TransientMemory {
	private static final long BLOCK_SIZE = 512 * 1024;
	private static final long MOST_CPU_ALIGNMENT = 16;
	private static final long MOST_GPU_ALIGNMENT = Long.highestOneBit(Long.MAX_VALUE);
	private static final int EVERY_USAGE = GpuBuffer.USAGE_COPY_DST | GpuBuffer.USAGE_COPY_SRC | GpuBuffer.USAGE_VERTEX
			| GpuBuffer.USAGE_INDEX | GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_UNIFORM_TEXEL_BUFFER
			| GpuBuffer.USAGE_INDIRECT_PARAMETERS;

	/** @param memory where the processor sees the contents, or 0 */
	//? if >=26.3
	private record Block(long handle, long memory, long size) implements TransientBlockAllocator.Allocator.Block {
		@Override
		public boolean suboptimal() {
			return false;
		}
	}
	//? else
	//- private record Block(long handle, long memory, long size) {
	//- }
	//-
	//- private record CpuBlock(long address) {
	//- }
	//? end

	/** Blocks that can be used again after a submission. */
	private record Used(long submission, Runnable release) {
	}

	private final WgpuDevice device;
	private final WgpuCommandEncoder encoder;
	//? if >=26.3
	private final TransientBlockAllocator<TransientBlockAllocator.Allocator.CpuBlock> cpu = new TransientBlockAllocator<>(
			BLOCK_SIZE, MOST_CPU_ALIGNMENT, TransientBlockAllocator.Allocator.CpuBlock.memalloc());
	//? else
	//- private final TransientBlockAllocator<CpuBlock> cpu = new TransientBlockAllocator<>(BLOCK_SIZE, MOST_CPU_ALIGNMENT,
	//- 		TransientBlockAllocator.Allocator.create(size -> new CpuBlock(MemoryUtil.nmemAllocChecked(size)), block -> MemoryUtil.nmemFree(block.address)));
	//? end
	/** The graphics card reads directly what the processor writes here, so nothing has to be copied. */
	private final TransientBlockAllocator<Block> mapped = this.blocks(EVERY_USAGE | GpuBuffer.USAGE_MAP_WRITE);
	private final TransientBlockAllocator<Block> gpu = this.blocks(EVERY_USAGE);
	private final ArrayDeque<Used> used = new ArrayDeque<>();

	WgpuTransientMemory(WgpuDevice device, WgpuCommandEncoder encoder) {
		this.device = device;
		this.encoder = encoder;
	}

	private TransientBlockAllocator<Block> blocks(@GpuBuffer.Usage int usage) {
		return new TransientBlockAllocator<>(BLOCK_SIZE, MOST_GPU_ALIGNMENT, TransientBlockAllocator.Allocator.create(
				size -> this.device.allocate("Transient memory", usage, size, Block::new),
				block -> this.device.commands().destroy(Command.DESTROY_BUFFER, block.handle)));
	}

	/** Everything that was handed out so far belongs to the submission that comes now. */
	void endSubmission() {
		this.cpu.rotate().run();
		this.used.add(new Used(this.encoder.current(), this.mapped.rotate()));
		// Only the graphics card writes here, and it does one submission after the other.
		this.gpu.rotate().run();
	}

	/** @param completed the last submission that the graphics card is done with */
	void reuse(long completed) {
		while (!this.used.isEmpty() && this.used.getFirst().submission <= completed) {
			this.used.removeFirst().release.run();
		}
	}

	/** Looks like a buffer of its own to the game, but only until the next submission. */
	private static final class Slice extends WgpuBuffer {
		private final WgpuCommandEncoder encoder;
		private final long submission;
		private boolean closed;

		Slice(WgpuDevice device, WgpuCommandEncoder encoder, Block block, @GpuBuffer.Usage int usage) {
			super(device, block.handle, 0, usage, block.size);
			this.encoder = encoder;
			this.submission = encoder.current();
		}

		@Override
		public boolean isClosed() {
			return this.closed || this.submission < this.encoder.current();
		}

		@Override
		public void close() {
			this.closed = true;
		}

		@Override
		public GpuBufferSlice.MappedView map(long offset, long length, boolean read, boolean write) {
			throw new IllegalStateException("Cannot map transient buffer");
		}

		@Override
		public GpuBufferSlice slice(long offset, long length) {
			throw new IllegalStateException("Cannot slice transient buffer");
		}

		@Override
		public GpuBufferSlice slice() {
			throw new IllegalStateException("Cannot slice transient buffer");
		}
	}

	private GpuBufferSlice slice(TransientBlockAllocator.Allocation<Block> part, @GpuBuffer.Usage int usage) {
		return new GpuBufferSlice(new Slice(this.device, this.encoder, part.block(), usage), part.offset(), part.size());
	}

	@Override
	public ByteBuffer allocateCpu(long size, long alignment, long minimum, long elementSize) {
		var part = this.cpu.allocate(size, alignment, minimum, elementSize);
		return MemoryUtil.memByteBuffer(part.block().address() + part.offset(), Math.toIntExact(part.size()));
	}

	@Override
	public GpuBufferSlice.MappedView allocateStaging(long size, long alignment, @GpuBuffer.Usage int usage, long minimum,
			long elementSize) {
		var part = this.mapped.allocate(size, alignment, minimum, elementSize);
		ByteBuffer memory = MemoryUtil.memByteBuffer(part.block().memory + part.offset(), Math.toIntExact(part.size()));
		return new GpuBufferSlice.MappedView(this.slice(part, usage), memory, () -> { });
	}

	@Override
	public GpuBufferSlice allocateGpu(long size, long alignment, @GpuBuffer.Usage int usage, long minimum,
			long elementSize) {
		return this.slice(this.gpu.allocate(size, alignment, minimum, elementSize), usage);
	}

	@Override
	public GpuBufferSlice.MappedView allocateGpuMapped(long size, long alignment, @GpuBuffer.Usage int usage, long minimum,
			long elementSize) {
		return this.allocateStaging(size, alignment, usage, minimum, elementSize);
	}

	/** Puts several pieces of data behind each other. Leaves out what doesn't fit any more. */
	@Override
	public GpuBufferSlice uploadStaging(List<ByteBuffer> data, long alignment, @GpuBuffer.Usage int usage, long minimum,
			long elementSize) {
		long size = 0;
		for (ByteBuffer piece : data) {
			size = Mth.roundToward(size + piece.remaining(), alignment);
		}
		GpuBufferSlice.MappedView view = this.allocateStaging(size, alignment, usage, minimum, elementSize);
		long target = MemoryUtil.memAddress(view.data());
		long room = view.slice().length();
		long offset = 0;
		for (ByteBuffer piece : data) {
			MemoryUtil.memCopy(MemoryUtil.memAddress(piece), target + offset, Math.min(room - offset, piece.remaining()));
			offset = Mth.roundToward(offset + piece.remaining(), alignment);
			if (offset >= room) {
				break;
			}
		}
		return view.slice();
	}

	@Override
	public GpuBufferSlice uploadGpu(List<ByteBuffer> data, long alignment, @GpuBuffer.Usage int usage, long minimum,
			long elementSize) {
		return this.uploadStaging(data, alignment, usage, minimum, elementSize);
	}

	/** Every piece gets a slice of its own. The big ones come first, so that the blocks are filled well. */
	@Override
	public List<GpuBufferSlice> multiUploadStaging(List<ByteBuffer> data, long alignment, @GpuBuffer.Usage int usage) {
		GpuBufferSlice[] slices = new GpuBufferSlice[data.size()];
		IntStream.range(0, slices.length).boxed()
				.sorted(Comparator.comparingInt((Integer index) -> data.get(index).remaining()).reversed())
				.forEach(index -> slices[index] = this.uploadStaging(data.get(index), alignment, usage));
		return Arrays.asList(slices);
	}

	@Override
	public List<GpuBufferSlice> multiUploadGpu(List<ByteBuffer> data, long alignment, @GpuBuffer.Usage int usage) {
		return this.multiUploadStaging(data, alignment, usage);
	}
}
