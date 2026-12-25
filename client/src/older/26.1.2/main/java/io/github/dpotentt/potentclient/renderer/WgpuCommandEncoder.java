package io.github.dpotentt.potentclient.renderer;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.buffers.GpuFence;
import com.mojang.blaze3d.platform.NativeImage;
//? if >=26.1
import com.mojang.blaze3d.systems.CommandEncoderBackend;
//? else
//- import com.mojang.blaze3d.systems.CommandEncoder;
//? end
import com.mojang.blaze3d.systems.GpuQuery;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.joml.Vector4f;
import org.joml.Vector4fc;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;

/**
 * Notes down everything that the game does with the graphics card, and hands it over when a frame is complete. OpenGL begins with the work
 * whenever it likes, and the game relies on that here, so {@link #await} hands over what there is if somebody has to wait for it.
 */
//? if >=26.1
final class WgpuCommandEncoder implements CommandEncoderBackend {
//? else
//- final class WgpuCommandEncoder implements CommandEncoder {
//? end
	/** Every pixel begins at a multiple of its size, and the biggest ones have this many bytes. */
	private static final int PIXEL_ALIGNMENT = 16;
	/** Buffers are copied fastest in groups of this many bytes. */
	private static final int COPY_ALIGNMENT = 4;
	/** The game asks several times in every frame whether something is done. Within so many nanoseconds, the answer hardly changes. */
	private static final long ANSWER_LASTS = 200_000;

	/** What the game wants to do when the graphics card is done with a submission. */
	private record Waiting(long submission, Runnable action) {
	}

	private final WgpuDevice device;
	private final Commands commands;
	private final Staging staging;
	private final ArrayDeque<Waiting> waiting = new ArrayDeque<>();
	/** The number of the submission that is being prepared. The first one has the number 1. */
	private long current = 1;
	private long completed;
	/** When the library was asked for the last time whether something is done, without waiting for it. */
	private long asked = System.nanoTime() - ANSWER_LASTS;
	private boolean inPass;

	WgpuCommandEncoder(WgpuDevice device, Commands commands) {
		this.device = device;
		this.commands = commands;
		this.staging = new Staging(device);
	}

	//? if >=26.1
	@Override
	//? end
	public boolean isInRenderPass() {
		return this.inPass;
	}

	private void leavePass() {
		if (this.inPass) {
			throw new IllegalStateException("Close the existing render pass before performing additional commands");
		}
	}

	/** Lets the graphics card begin with everything so far. */
	void submit() {
		this.leavePass();
		this.staging.endSubmission(this.current);
		this.device.destroyWhatWasClosed();
		this.completed = this.device.library().submit(this.commands.address(), this.commands.length());
		this.commands.clear();
		this.current++;
		this.staging.reuse(this.completed);
		this.device.reportMessages();
		while (!this.waiting.isEmpty() && this.waiting.peek().submission <= this.completed) {
			this.waiting.remove().action.run();
		}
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

	private static Vector4fc color(int argb) {
		return new Vector4f(argb >> 16 & 0xFF, argb >> 8 & 0xFF, argb & 0xFF, argb >>> 24).div(0xFF);
	}

	@Override
	public WgpuRenderPass createRenderPass(Supplier<String> label, GpuTextureView color, OptionalInt clearColor) {
		return this.createRenderPass(label, color, clearColor, null, OptionalDouble.empty());
	}

	@Override
	public WgpuRenderPass createRenderPass(Supplier<String> label, GpuTextureView color, OptionalInt clearColor, @Nullable GpuTextureView depth,
			OptionalDouble clearDepth) {
		this.leavePass();
		withName(this.device.isDebuggingEnabled() ? label : () -> "", name -> PassWriter.write(this.commands, name, 0, 0, color.getWidth(0),
				color.getHeight(0), WgpuTextureView.handleOf(color), clearColor.isPresent() ? color(clearColor.getAsInt()) : null,
				depth == null ? 0 : WgpuTextureView.handleOf(depth), clearDepth));
		this.inPass = true;
		return new WgpuRenderPass(this.device, this, color.getWidth(0), color.getHeight(0));
	}

	void endPass() {
		this.inPass = false;
		this.commands.endPass();
	}

	@Override
	public void clearColorTexture(GpuTexture texture, int color) {
		this.commands.clearColor(WgpuTexture.handleOf(texture), color(color));
	}

	@Override
	public void clearColorAndDepthTextures(GpuTexture colorTexture, int color, GpuTexture depthTexture, double depth) {
		this.clearColorTexture(colorTexture, color);
		this.clearDepthTexture(depthTexture, depth);
	}

	@Override
	public void clearDepthTexture(GpuTexture texture, double depth) {
		this.commands.clearDepth(WgpuTexture.handleOf(texture), (float) depth);
	}

	@Override
	public void clearColorAndDepthTextures(GpuTexture colorTexture, int color, GpuTexture depthTexture, double depth, int x, int y, int width, int height) {
		this.leavePass();
		// The game may ask for more than there is.
		int right = Math.min(x + width, colorTexture.getWidth(0)), top = Math.min(y + height, colorTexture.getHeight(0));
		int left = Math.max(x, 0), bottom = Math.max(y, 0);
		if (left >= right || bottom >= top) {
			return;
		}
		try (var colorView = this.device.createTextureView(colorTexture, 0, 1); var depthView = this.device.createTextureView(depthTexture, 0, 1)) {
			PassWriter.write(this.commands, PassWriter.NO_NAME, left, bottom, right - left, top - bottom, WgpuTextureView.handleOf(colorView), color(color),
					WgpuTextureView.handleOf(depthView), OptionalDouble.of(depth));
			this.commands.endPass();
		}
	}

	/** Copies something into a buffer that was just created. That is allowed in the middle of a pass, too. */
	void fillBuffer(WgpuBuffer buffer, ByteBuffer data) {
		Staging.Place place = this.staging.upload(data, COPY_ALIGNMENT);
		this.commands.fillBuffer(place.buffer(), place.offset(), buffer.handle(), 0, data.remaining());
	}

	@Override
	public void writeToBuffer(GpuBufferSlice destination, ByteBuffer data) {
		Staging.Place place = this.staging.upload(data, COPY_ALIGNMENT);
		this.commands.copyBuffer(place.buffer(), place.offset(), WgpuBuffer.handleOf(destination.buffer()), destination.offset(), data.remaining());
	}

	//? if <=1.21.11
	//- @Override
	//- public GpuBuffer.MappedView mapBuffer(GpuBuffer buffer, boolean read, boolean write) {
	//- 	return this.mapBuffer(buffer.slice(), read, write);
	//- }
	//-
	//? end
	@Override
	public GpuBuffer.MappedView mapBuffer(GpuBufferSlice slice, boolean read, boolean write) {
		return ((WgpuBuffer) slice.buffer()).map(slice.offset(), slice.length(), read, write);
	}

	@Override
	public void copyToBuffer(GpuBufferSlice source, GpuBufferSlice target) {
		this.commands.copyBuffer(WgpuBuffer.handleOf(source.buffer()), source.offset(), WgpuBuffer.handleOf(target.buffer()), target.offset(),
				source.length());
	}

	//? if <=1.21.11
	//- @Override
	//- public void writeToTexture(GpuTexture destination, NativeImage source) {
	//- 	this.writeToTexture(destination, source, 0, 0, 0, 0, destination.getWidth(0), destination.getHeight(0), 0, 0);
	//- }
	//-
	//? end
	@Override
	public void writeToTexture(GpuTexture destination, NativeImage source, int mip, int layer, int x, int y, int width, int height, int sourceX, int sourceY) {
		int pixel = source.format().components(), row = width * pixel;
		Staging.Place place = this.staging.allocate((long) row * height, PIXEL_ALIGNMENT);
		long from = source.getPointer() + ((long) sourceY * source.getWidth() + sourceX) * pixel;
		for (int line = 0; line < height; line++) {
			MemoryUtil.memCopy(from + (long) line * source.getWidth() * pixel, place.memory() + (long) line * row, row);
		}
		this.write(destination, place, source.format(), mip, layer, x, y, width, height);
	}

	@Override
	public void writeToTexture(GpuTexture destination, ByteBuffer source, NativeImage.Format format, int mip, int layer, int x, int y, int width,
			int height) {
		this.write(destination, this.staging.upload(source, PIXEL_ALIGNMENT), format, mip, layer, x, y, width, height);
	}

	private void write(GpuTexture destination, Staging.Place place, NativeImage.Format format, int mip, int layer, int x, int y, int width, int height) {
		if (width == 0 || height == 0 || mip >= WgpuDevice.mostMips(destination.getWidth(0), destination.getHeight(0))) {
			return;
		}
		int size = destination.getFormat().pixelSize();
		if (format.components() != size) {
			throw new IllegalArgumentException("A picture in the format " + format + " doesn't fit into a texture in the format " + destination.getFormat());
		}
		this.commands.copyBufferToTexture(place.buffer(), place.offset(), width, WgpuTexture.handleOf(destination), mip, layer, x, y, width, height);
	}

	@Override
	public void copyTextureToBuffer(GpuTexture source, GpuBuffer destination, long offset, Runnable whenDone, int mip) {
		this.copyTextureToBuffer(source, destination, offset, whenDone, mip, 0, 0, source.getWidth(mip), source.getHeight(mip));
	}

	@Override
	public void copyTextureToBuffer(GpuTexture source, GpuBuffer destination, long offset, Runnable whenDone, int mip, int x, int y, int width, int height) {
		this.waiting.add(new Waiting(this.current, whenDone));
		this.commands.copyTextureToBuffer(WgpuTexture.handleOf(source), mip, x, y, width, height, WgpuBuffer.handleOf(destination), offset);
	}

	@Override
	public void copyTextureToTexture(GpuTexture source, GpuTexture destination, int mip, int x, int y, int sourceX, int sourceY, int width, int height) {
		int most = Math.min(WgpuDevice.mostMips(source.getWidth(0), source.getHeight(0)),
				WgpuDevice.mostMips(destination.getWidth(0), destination.getHeight(0)));
		if (width == 0 || height == 0 || mip >= most) {
			return;
		}
		this.commands.copyTexture(WgpuTexture.handleOf(source), WgpuTexture.handleOf(destination), mip, x, y, sourceX, sourceY, width, height);
	}

	@Override
	public void presentTexture(GpuTextureView view) {
		this.device.surface().show(view);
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
			this.submit();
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
	public GpuQuery timerQueryBegin() {
		return new WgpuTimer(this.device);
	}

	@Override
	public void timerQueryEnd(GpuQuery query) {
		((WgpuTimer) query).stop();
	}
}
