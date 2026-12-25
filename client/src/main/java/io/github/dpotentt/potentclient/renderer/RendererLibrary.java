package io.github.dpotentt.potentclient.renderer;

import static io.github.dpotentt.potentclient.natives.NativeLibrary.run;
import static java.lang.foreign.ValueLayout.JAVA_FLOAT;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

//? if >=26.2
import com.mojang.renderpearl.api.device.GpuDeviceLossException;
//? end
import com.mojang.renderpearl.api.device.GpuOutOfMemoryException;
import io.github.dpotentt.potentclient.natives.NativeException;
import io.github.dpotentt.potentclient.natives.NativeLibrary;
import java.lang.invoke.MethodHandle;
import java.nio.ByteBuffer;
import java.nio.LongBuffer;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

/**
 * The functions of the renderer. The other side is {@code renderer/ffi/src/lib.rs}, which says what each of them does.
 */
@SuppressWarnings("restricted")
final class RendererLibrary {
	/** What stands for a time that isn't known yet. */
	static final long NO_TIME = -1;
	/** For development: tells regularly where the graphics card spends its time. */
	private static final boolean PROFILE = Boolean.getBoolean("potent.renderer.profile");
	/** For development: looks for things that are missing because the renderer thought that they were hidden. */
	private static final boolean CHECK = Boolean.getBoolean("potent.renderer.check");
	/** For tests: always leaves out what is hidden, even if there is nothing to gain. */
	private static final boolean EAGER = Boolean.getBoolean("potent.renderer.eager");

	private final NativeLibrary library;
	private final MethodHandle close;
	private final MethodHandle message;
	private final MethodHandle describe;
	private final MethodHandle createBuffer;
	private final MethodHandle createTexture;
	private final MethodHandle createView;
	private final MethodHandle createSampler;
	private final MethodHandle createQueries;
	private final MethodHandle createPipeline;
	private final MethodHandle submit;
	private final MethodHandle await;
	private final MethodHandle times;
	private final MethodHandle time;
	private final MethodHandle createSurface;
	private final MethodHandle surfaceModes;
	private final MethodHandle configureSurface;
	private final MethodHandle acquire;
	private final MethodHandle present;
	private final MethodHandle destroySurface;

	/** The address of the renderer, or 0 when it's closed. */
	private volatile long renderer;

	/**
	 * Connects to the graphics card.
	 *
	 * @param debug         give things their names, and use the Vulkan validation layer if there is one
	 * @param allowSoftware also accept drivers that draw with the processor
	 */
	RendererLibrary(NativeLibrary library, boolean debug, boolean allowSoftware) {
		this.library = library;
		this.close = library.function("potent_close", null, JAVA_LONG);
		this.message = library.function("potent_message", JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_INT);
		this.describe = library.function("potent_describe", JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_INT);
		this.createBuffer = library.function("potent_create_buffer", JAVA_LONG,
				JAVA_LONG, JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_INT, JAVA_LONG);
		this.createTexture = library.function("potent_create_texture", JAVA_LONG,
				JAVA_LONG, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_LONG, JAVA_INT);
		this.createView = library.function("potent_create_view", JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_INT, JAVA_INT);
		this.createSampler = library.function("potent_create_sampler", JAVA_LONG,
				JAVA_LONG, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_FLOAT);
		this.createQueries = library.function("potent_create_queries", JAVA_LONG, JAVA_LONG, JAVA_INT);
		this.createPipeline = library.function("potent_create_pipeline", JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG);
		this.submit = library.function("potent_submit", JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG);
		this.await = library.function("potent_wait", JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG);
		this.times = library.function("potent_times", JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_INT, JAVA_INT, JAVA_LONG);
		this.time = library.function("potent_time", JAVA_LONG, JAVA_LONG);
		this.createSurface = library.function("potent_create_surface", JAVA_LONG,
				JAVA_LONG, JAVA_INT, JAVA_LONG, JAVA_LONG);
		this.surfaceModes = library.function("potent_surface_modes", JAVA_INT, JAVA_LONG, JAVA_LONG);
		this.configureSurface = library.function("potent_configure_surface", JAVA_INT,
				JAVA_LONG, JAVA_LONG, JAVA_INT, JAVA_INT, JAVA_INT);
		this.acquire = library.function("potent_acquire", JAVA_INT, JAVA_LONG, JAVA_LONG);
		this.present = library.function("potent_present", JAVA_INT, JAVA_LONG, JAVA_LONG);
		this.destroySurface = library.function("potent_destroy_surface", null, JAVA_LONG, JAVA_LONG);

		MethodHandle open = library.function("potent_open", JAVA_LONG, JAVA_INT);
		int options = (debug ? 1 : 0) | (allowSoftware ? 2 : 0) | (PROFILE ? 4 : 0) | (CHECK ? 8 : 0) | (EAGER ? 16 : 0);
		this.renderer = this.unlessFailed(run(() -> (long) open.invokeExact(options)));
	}

	private long unlessFailed(long result) {
		if (result == 0) {
			throw this.whatFailed();
		}
		return result;
	}

	/** The reason why the last function failed on this thread. */
	private RuntimeException whatFailed() {
		NativeException failure = this.library.whatFailed();
		return switch (failure.kind()) {
			//? if >=26.2
			case LOST -> new GpuDeviceLossException(failure.getMessage());
			//? end
			case OUT_OF_MEMORY -> new GpuOutOfMemoryException(failure.getMessage());
			default -> failure;
		};
	}

	/** The next message for the log, with 1 for information, 2 for warnings and 3 for errors. Null if there is none. */
	NativeLibrary.@Nullable Told nextMessage() {
		NativeLibrary.Told told = NativeLibrary.told((target, room) -> (long) this.message.invokeExact(this.renderer, target, room));
		return told.number() == 0 ? null : told;
	}

	/** Everything about the graphics card, one {@code name=value} per line. */
	String describe() {
		return NativeLibrary.told((target, room) -> (int) this.describe.invokeExact(this.renderer, target, room)).text();
	}

	/** @param memory gets the address of the buffer's contents, if the processor can see them */
	long createBuffer(int usage, long size, @Nullable String label, LongBuffer memory) {
		try (MemoryStack stack = MemoryStack.stackPush()) {
			ByteBuffer text = stack.UTF8Safe(label, false);
			int length = text == null ? 0 : text.remaining();
			return this.unlessFailed(run(() -> (long) this.createBuffer.invokeExact(this.renderer, usage, size,
					MemoryUtil.memAddressSafe(text), length, MemoryUtil.memAddress(memory))));
		}
	}

	long createTexture(int usage, int format, int width, int height, int layers, int mips, @Nullable String label) {
		try (MemoryStack stack = MemoryStack.stackPush()) {
			ByteBuffer text = stack.UTF8Safe(label, false);
			int length = text == null ? 0 : text.remaining();
			return this.unlessFailed(run(() -> (long) this.createTexture.invokeExact(this.renderer, usage, format,
					width, height, layers, mips, MemoryUtil.memAddressSafe(text), length)));
		}
	}

	long createView(long texture, int firstMip, int mips) {
		return this.unlessFailed(run(() -> (long) this.createView.invokeExact(this.renderer, texture, firstMip, mips)));
	}

	long createSampler(int addressU, int addressV, int min, int mag, int anisotropy, float maxLod) {
		return this.unlessFailed(run(() -> (long) this.createSampler.invokeExact(this.renderer, addressU, addressV,
				min, mag, anisotropy, maxLod)));
	}

	long createQueries(int count) {
		return this.unlessFailed(run(() -> (long) this.createQueries.invokeExact(this.renderer, count)));
	}

	/** May be called on any thread. */
	long createPipeline(long data, long length) {
		return this.unlessFailed(run(() -> (long) this.createPipeline.invokeExact(this.renderer, data, length)));
	}

	/** Returns the number of the last submission that the graphics card is done with. */
	long submit(long commands, long count) {
		return this.unlessNegative(run(() -> (long) this.submit.invokeExact(this.renderer, commands, count)));
	}

	/** Returns the number of the last submission that the graphics card is done with, also if the time was too short. */
	long await(long submission, long nanoseconds) {
		return this.unlessNegative(run(() -> (long) this.await.invokeExact(this.renderer, submission, nanoseconds)));
	}

	private long unlessNegative(long result) {
		if (result < 0) {
			throw this.whatFailed();
		}
		return result;
	}

	/** Fills the buffer with times, or with {@link #NO_TIME}. */
	void times(long queries, int first, LongBuffer times) {
		this.unlessFailed(run(() -> (int) this.times.invokeExact(this.renderer, queries, first, times.remaining(),
				MemoryUtil.memAddress(times))));
	}

	/** The graphics card's own time right now. */
	long time() {
		return this.unlessFailed(run(() -> (long) this.time.invokeExact(this.renderer)));
	}

	long createSurface(int kind, long first, long second) {
		return this.unlessFailed(run(() -> (long) this.createSurface.invokeExact(this.renderer, kind, first, second)));
	}

	/** One bit for each of the game's present modes. */
	int surfaceModes(long surface) {
		return (int) this.unlessFailed(run(() -> (int) this.surfaceModes.invokeExact(this.renderer, surface)));
	}

	void configureSurface(long surface, int width, int height, int mode) {
		this.unlessFailed(run(() -> (int) this.configureSurface.invokeExact(this.renderer, surface, width, height, mode)));
	}

	/** Returns whether the surface still fits the window perfectly. */
	boolean acquire(long surface) {
		return this.unlessFailed(run(() -> (int) this.acquire.invokeExact(this.renderer, surface))) == 1;
	}

	void present(long surface) {
		this.unlessFailed(run(() -> (int) this.present.invokeExact(this.renderer, surface)));
	}

	void destroySurface(long surface) {
		run(() -> {
			this.destroySurface.invokeExact(this.renderer, surface);
			return 0;
		});
	}

	/** Everything that was created goes away, too. Later calls fail with an ordinary exception. */
	void close() {
		long open = this.renderer;
		this.renderer = 0;
		if (open != 0) {
			run(() -> {
				this.close.invokeExact(open);
				return 0;
			});
		}
	}
}
