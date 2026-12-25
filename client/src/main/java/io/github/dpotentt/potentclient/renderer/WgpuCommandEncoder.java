package io.github.dpotentt.potentclient.renderer;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.GpuFence;
import com.mojang.renderpearl.api.commands.GpuQueryPool;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.backend.api.CommandEncoderBackend;
import com.mojang.renderpearl.backend.api.RenderPassBackend;
import java.nio.ByteBuffer;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.joml.Vector4fc;
import org.lwjgl.system.MemoryUtil;

/** Notes down everything that the game does with the graphics card, and hands it over when a frame is complete. */
final class WgpuCommandEncoder implements CommandEncoderBackend {
	/** Every pixel begins at a multiple of its size, and the biggest ones have this many bytes. */
	private static final int PIXEL_ALIGNMENT = 16;
	/** Buffers are copied fastest in groups of this many bytes. */
	private static final int COPY_ALIGNMENT = 4;
	/** The game asks several times in every frame whether something is done. Within so many nanoseconds, the answer hardly changes. */
	private static final long ANSWER_LASTS = 200_000;

	private final WgpuDevice device;
	private final Commands commands;
	private final WgpuTransientMemory transientMemory;
	/** The number of the submission that is being prepared. The first one has the number 1. */
	private long current = 1;
	private long completed;
	/** When the library was asked for the last time whether something is done, without waiting for it. */
	private long asked = System.nanoTime() - ANSWER_LASTS;
	private boolean inPass;
	//? if <=26.3
	//-
	//- /** What the game wants to do when the graphics card is done with a submission. */
	//- private record Waiting(long submission, Runnable action) {
	//- }
	//-
	//- private final java.util.ArrayDeque<Waiting> waiting = new java.util.ArrayDeque<>();
	//? end

	WgpuCommandEncoder(WgpuDevice device, Commands commands) {
		this.device = device;
		this.commands = commands;
		this.transientMemory = new WgpuTransientMemory(device, this);
	}

	long current() {
		return this.current;
	}

	private void leavePass() {
		if (this.inPass) {
			throw new IllegalStateException("This can't be done while inside RenderPass");
		}
	}

	@Override
	public void submit() {
		this.leavePass();
		this.transientMemory.endSubmission();
		this.device.destroyWhatWasClosed();
		this.completed = this.device.library().submit(this.commands.address(), this.commands.length());
		this.commands.clear();
		this.current++;
		this.transientMemory.reuse(this.completed);
		this.device.reportMessages();
		//? if <=26.3
		//- while (!this.waiting.isEmpty() && this.waiting.peek().submission <= this.completed) {
		//- 	this.waiting.remove().action.run();
		//- }
		//? end
	}

	@Override
	public WgpuTransientMemory transientMemory() {
		return this.transientMemory;
	}

	/** Hands a name over in the form that Rust reads. */
	static void withName(Supplier<String> name, Consumer<ByteBuffer> action) {
		ByteBuffer text = MemoryUtil.memUTF8(name.get(), false);
		try {
			action.accept(text);
		} finally {
			MemoryUtil.memFree(text);
		}
	}

	@Override
	public RenderPassBackend createRenderPass(RenderPassDescriptor descriptor) {
		this.leavePass();
		withName(this.device.isDebuggingEnabled() ? descriptor.label() : () -> "",
				name -> PassWriter.write(this.commands, descriptor, name));
		this.inPass = true;
		//? if >=26.3
		return new WgpuRenderPass(this.commands, this.device.isDebuggingEnabled());
		//? else
		//- return new WgpuRenderPass(this.device);
		//? end
	}

	@Override
	public void submitRenderPass() {
		if (!this.inPass) {
			throw new IllegalStateException("Cannot submit a renderpass if one hasn't been started!");
		}
		this.inPass = false;
		this.commands.endPass();
	}

	@Override
	public void clearColorTexture(GpuTexture texture, Vector4fc color) {
		this.commands.clearColor(WgpuTexture.handleOf(texture), color);
	}

	@Override
	public void clearColorAndDepthTextures(GpuTexture colorTexture, Vector4fc color, GpuTexture depthTexture,
			double depth) {
		this.clearColorTexture(colorTexture, color);
		this.clearDepthTexture(depthTexture, depth);
	}

	@Override
	public void clearDepthTexture(GpuTexture texture, double depth) {
		this.commands.clearDepth(WgpuTexture.handleOf(texture), (float) depth);
	}

	//? if >=26.4
	@Override
	public void clearStencilTexture(GpuTexture texture, byte value) {
		this.commands.clearStencil(WgpuTexture.handleOf(texture), Byte.toUnsignedInt(value));
	}
	//? else
	//- @Override
	//- public void clearColorAndDepthTextures(GpuTexture colorTexture, Vector4fc color, GpuTexture depthTexture, double depth,
	//? end
	//? if >=26.3 <=26.3
	//- 		int x, int y, int width, int height, int mip) {
	//? elif <=26.2
	//- 		int x, int y, int width, int height) {
	//- 	int mip = 0;
	//? end
	//? if <=26.3
	//- 	this.leavePass();
	//- 	try (var colorView = this.device.createTextureView(colorTexture, mip, 1);
	//- 			var depthView = this.device.createTextureView(depthTexture, mip, 1)) {
	//- 		PassWriter.clear(this.commands, WgpuTextureView.handleOf(colorView), color, WgpuTextureView.handleOf(depthView), (float) depth,
	//- 				x, y, width, height);
	//- 		this.commands.endPass();
	//- 	}
	//- }
	//? end

	/** Copies something into a buffer that was just created. That is allowed in the middle of a pass, too. */
	void fillBuffer(WgpuBuffer buffer, ByteBuffer data) {
		GpuBufferSlice staging = this.transientMemory.uploadStaging(data, COPY_ALIGNMENT, GpuBuffer.USAGE_COPY_SRC);
		this.commands.fillBuffer(WgpuBuffer.handleOf(staging.buffer()), staging.offset(), buffer.handle(), 0,
				data.remaining());
	}

	@Override
	public void writeToBuffer(GpuBufferSlice destination, ByteBuffer data) {
		GpuBufferSlice staging = this.transientMemory.uploadStaging(data, COPY_ALIGNMENT, GpuBuffer.USAGE_COPY_SRC);
		this.commands.copyBuffer(WgpuBuffer.handleOf(staging.buffer()), staging.offset(),
				WgpuBuffer.handleOf(destination.buffer()), destination.offset(), data.remaining());
	}

	@Override
	public void copyToBuffer(GpuBufferSlice source, GpuBufferSlice target) {
		this.commands.copyBuffer(WgpuBuffer.handleOf(source.buffer()), source.offset(),
				WgpuBuffer.handleOf(target.buffer()), target.offset(), source.length());
	}

	@Override
	public void writeToTexture(GpuTexture destination, ByteBuffer source, int mip, int layer, int x, int y, int width,
			int height) {
		GpuBufferSlice staging = this.transientMemory.uploadStaging(source, PIXEL_ALIGNMENT, GpuBuffer.USAGE_COPY_SRC);
		this.commands.copyBufferToTexture(WgpuBuffer.handleOf(staging.buffer()), staging.offset(), width,
				WgpuTexture.handleOf(destination), mip, layer, x, y, width, height);
	}

	@Override
	public void copyBufferToTexture(GpuBufferSlice source, int sourceX, int sourceY, int sourceWidth, int sourceHeight,
			GpuTexture destination, int x, int y, int width, int height, int mip, int layer) {
		long firstPixel = sourceX + (long) sourceY * sourceWidth;
		this.commands.copyBufferToTexture(WgpuBuffer.handleOf(source.buffer()),
				source.offset() + firstPixel * destination.getFormat().blockSize(), sourceWidth,
				WgpuTexture.handleOf(destination), mip, layer, x, y, width, height);
	}

	//? if >=26.4
	@Override
	public void copyTextureToBuffer(GpuTexture source, GpuBuffer destination, long offset, int mip, int x, int y,
			int width, int height) {
	//? else
	//- @Override
	//- public void copyTextureToBuffer(GpuTexture source, GpuBuffer destination, long offset, Runnable whenDone, int mip) {
	//- 	this.copyTextureToBuffer(source, destination, offset, whenDone, mip, 0, 0, source.getWidth(mip), source.getHeight(mip));
	//- }
	//-
	//- @Override
	//- public void copyTextureToBuffer(GpuTexture source, GpuBuffer destination, long offset, Runnable whenDone, int mip, int x, int y,
	//- 		int width, int height) {
	//- 	this.waiting.add(new Waiting(this.current, whenDone));
	//? end
		this.commands.copyTextureToBuffer(WgpuTexture.handleOf(source), mip, x, y, width, height,
				WgpuBuffer.handleOf(destination), offset);
	}

	@Override
	public void copyTextureToTexture(GpuTexture source, GpuTexture destination, int mip, int x, int y, int sourceX,
			int sourceY, int width, int height) {
		this.commands.copyTexture(WgpuTexture.handleOf(source), WgpuTexture.handleOf(destination), mip, x, y, sourceX,
				sourceY, width, height);
	}

	/** Returns whether the graphics card is done with a submission, after waiting for at most this long. */
	private boolean await(long submission, long nanoseconds) {
		if (this.completed >= submission) {
			return true;
		}
		if (submission == this.current) {
			if (nanoseconds == 0) {
				return false;
			}
			throw new IllegalStateException("Cannot wait on a fence for the current submit");
		}
		if (nanoseconds == 0) {
			long now = System.nanoTime();
			if (now - this.asked < ANSWER_LASTS) {
				return false;
			}
			this.asked = now;
		}
		this.completed = this.device.library().await(submission, nanoseconds);
		return this.completed >= submission;
	}

	@Override
	public GpuFence createFence() {
		long submission = this.current;
		return new GpuFence() {
			private boolean done;

			@Override
			public boolean awaitCompletion(long nanoseconds) {
				if (!this.done) {
					this.done = WgpuCommandEncoder.this.await(submission, nanoseconds);
				}
				return this.done;
			}

			@Override
			public void close() {
				this.done = true;
			}
		};
	}

	@Override
	public void writeTimestamp(GpuQueryPool pool, int index) {
		this.commands.writeTimestamp(WgpuQueryPool.handleOf(pool), index);
	}
}
