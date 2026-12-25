package io.github.dpotentt.potentclient.renderer;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.GpuQueryPool;
import com.mojang.renderpearl.api.device.DeviceFeatures;
import com.mojang.renderpearl.api.device.DeviceInfo;
import com.mojang.renderpearl.api.device.DeviceLimits;
import com.mojang.renderpearl.api.device.DeviceType;
import com.mojang.renderpearl.api.device.HintsAndWorkarounds;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.textures.AddressMode;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
//? if >=26.3
import com.mojang.renderpearl.backend.api.BackendRenderPipeline;
//? else
//- import com.mojang.blaze3d.pipeline.RenderPipeline;
//- import com.mojang.blaze3d.shaders.ShaderSource;
//? end
import com.mojang.renderpearl.backend.api.CommandEncoderBackend;
import com.mojang.renderpearl.backend.api.GpuDeviceBackend;
import com.mojang.renderpearl.backend.api.GpuSurfaceBackend;
import io.github.dpotentt.potentclient.PotentClient;
import io.github.dpotentt.potentclient.natives.NativeException;
import io.github.dpotentt.potentclient.natives.NativeLibrary;
import java.nio.ByteBuffer;
import java.nio.LongBuffer;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
//? if >=26.3
import java.util.function.BooleanSupplier;
//? end
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryStack;

/** The graphics card, as Minecraft wants to use it. Everything really happens in Rust, in {@code renderer/core}. */
final class WgpuDevice implements GpuDeviceBackend {
	/** What the game shows on its F3 screen and writes into its log and its crash reports. */
	static final String NAME = "Potent (wgpu)";
	/** For the tests: what the renderer complains about stops the game, so that no mistake goes unnoticed. */
	static final boolean STRICT = Boolean.getBoolean("potent.renderer.strict");

	private static final int MESSAGES_TO_KEEP = 20;
	//? if <=26.2
	//- /** Into how many the game can draw at once. */
	//- private static final int MOST_PICTURES = 8;
	//? end
	private static final int ERROR = 3;
	private static final int WARNING = 2;

	/** @param command how to destroy it */
	private record Closed(Command command, long handle) {
	}

	private final RendererLibrary library;
	private final DeviceInfo info;
	private final boolean debug;
	private final Commands commands = new Commands();
	private final WgpuCommandEncoder encoder;
	private final Queue<Closed> closed = new ConcurrentLinkedQueue<>();
	private final Set<String> reported = new HashSet<>();
	private final ArrayDeque<String> lastMessages = new ArrayDeque<>();

	//? if >=26.3
	WgpuDevice(RendererLibrary library) {
	//? else
	//- private final Pipelines pipelines;
	//-
	//- WgpuDevice(RendererLibrary library, ShaderSource shaders) {
	//- 	this.pipelines = new Pipelines(this, shaders);
	//? end
		this.library = library;
		Map<String, String> about = library.describe().lines().map(line -> line.split("=", 2))
				.collect(Collectors.toMap(line -> line[0], line -> line[1]));
		this.info = info(about);
		this.debug = Boolean.parseBoolean(about.get("debug"));
		this.encoder = new WgpuCommandEncoder(this, this.commands);
		TerrainCulling.offer(Boolean.parseBoolean(about.get("culling")) ? this.commands : null);
		this.reportMessages();
	}

	private static DeviceInfo info(Map<String, String> about) {
		DeviceLimits limits = new DeviceLimits(
				Integer.parseInt(about.get("max_anisotropy")),
				Integer.parseInt(about.get("uniform_alignment")),
				Integer.parseInt(about.get("max_texture_size")),
				Long.parseLong(about.get("max_buffer_size")),
				Integer.MAX_VALUE,
				//? if >=26.3
				Integer.parseInt(about.get("max_indirect_draws")),
				Integer.parseInt(about.get("max_texels")));
				//? else
				//- MOST_PICTURES);
				//? end
		boolean wireframe = Boolean.parseBoolean(about.get("wireframe"));
		//? if >=26.4
		DeviceFeatures features = new DeviceFeatures(false, wireframe, true, true, false, true, true, true, true);
		//? elif >=26.3
		//- DeviceFeatures features = new DeviceFeatures(wireframe, true, true, false, true, true, true, true);
		//? else
		//- DeviceFeatures features = new DeviceFeatures(true, true, false, true, true, true, true);
		//? end
		return new DeviceInfo(about.get("name"), vendor(Integer.parseInt(about.get("vendor"))), about.get("driver"), true,
				NAME, Float.parseFloat(about.get("timestamp_period")), limits, features,
				Set.of(about.get("extensions").split(",")), new HintsAndWorkarounds(false, false, false, false),
				DeviceType.valueOf(about.get("type")));
	}

	/** The same names as in the game's own Vulkan renderer. */
	private static String vendor(int id) {
		return switch (id) {
			case 0x1002, 0x1022 -> "AMD";
			case 0x106B -> "APPLE";
			case 0x10DE, 0x12D2 -> "NVIDIA";
			case 0x13B5 -> "ARM";
			case 0x5143 -> "QUALCOMM";
			case 0x8086 -> "INTEL";
			default -> "0x" + Integer.toHexString(id);
		};
	}

	RendererLibrary library() {
		return this.library;
	}

	Commands commands() {
		return this.commands;
	}

	@Override
	public DeviceInfo getDeviceInfo() {
		return this.info;
	}

	@Override
	public boolean isDebuggingEnabled() {
		return this.debug;
	}

	@Override
	//? if >=26.4
	public GpuSurfaceBackend createSurface(long window, BooleanSupplier isIconified, boolean dxgi) {
	//? elif >=26.3
	//- public GpuSurfaceBackend createSurface(long window, BooleanSupplier isIconified) {
	//? else
	//- public GpuSurfaceBackend createSurface(long window) {
	//? end
		return new WgpuSurface(this, window);
	}

	@Override
	public CommandEncoderBackend createCommandEncoder() {
		return this.encoder;
	}

	@Override
	public GpuSampler createSampler(AddressMode addressModeU, AddressMode addressModeV, FilterMode min, FilterMode mag,
			int anisotropy, OptionalDouble maxLod) {
		WgpuSampler.Kind kind = new WgpuSampler.Kind(addressModeU, addressModeV, min, mag, anisotropy, maxLod);
		return new WgpuSampler(this, kind, kind.create(this.library));
	}

	//? if <=26.2
	//- @Override
	//- public GpuTexture createTexture(@Nullable Supplier<String> label, @GpuTexture.Usage int usage, GpuFormat format, int width, int height, int layers,
	//- 		int mips) {
	//- 	return this.createTexture(this.debug && label != null ? label.get() : null, usage, format, width, height, layers, mips);
	//- }
	//-
	//- @Override
	//- public GpuTextureView createTextureView(GpuTexture texture) {
	//- 	return this.createTextureView(texture, 0, texture.getMipLevels());
	//- }
	//? end

	@Override
	public GpuTexture createTexture(@Nullable String label, @GpuTexture.Usage int usage, GpuFormat format, int width,
			int height, int layers, int mips) {
		String name = this.debug && label != null ? label : "";
		long handle = this.library.createTexture(usage, format.ordinal(), width, height, layers, mips, name);
		return new WgpuTexture(this, handle, usage, name, format, width, height, layers, mips);
	}

	@Override
	public GpuTextureView createTextureView(GpuTexture texture, int firstMip, int mips) {
		WgpuTexture ours = (WgpuTexture) texture;
		return new WgpuTextureView(this, this.library.createView(ours.handle(), firstMip, mips), ours, firstMip, mips);
	}

	@FunctionalInterface
	interface Allocated<T> {
		T create(long handle, long memory, long size);
	}

	/** @param result gets the handle, the address for the processor (or 0) and the size */
	<T> T allocate(@Nullable String label, @GpuBuffer.Usage int usage, long size, Allocated<T> result) {
		try (MemoryStack stack = MemoryStack.stackPush()) {
			LongBuffer memory = stack.longs(0);
			long handle = this.library.createBuffer(usage, size, this.debug ? label : null, memory);
			return result.create(handle, memory.get(0), size);
		}
	}

	@Override
	public WgpuBuffer createBuffer(@Nullable Supplier<String> label, @GpuBuffer.Usage int usage, long size) {
		String name = this.debug && label != null ? label.get() : null;
		return this.allocate(name, usage, size, (handle, memory, length) -> new WgpuBuffer(this, handle, memory, usage, length));
	}

	@Override
	public GpuBuffer createBuffer(@Nullable Supplier<String> label, @GpuBuffer.Usage int usage, ByteBuffer data) {
		WgpuBuffer buffer = this.createBuffer(label, usage | GpuBuffer.USAGE_COPY_DST, data.remaining());
		this.encoder.fillBuffer(buffer, data);
		if ((usage & GpuBuffer.USAGE_INDEX) != 0) {
			buffer.rememberIndices(data);
		}
		return buffer;
	}

	//? if >=26.3
	/** The game calls this on several threads at once. */
	@Override
	public BackendRenderPipeline.Pending compilePipeline(CompiledRenderPipeline.CreateInfo description) {
		try (PacketWriter data = PipelineWriter.write(description)) {
			WgpuPipeline pipeline = new WgpuPipeline(this, this.library.createPipeline(data.address(), data.length()),
					description.primitiveTopology() == PrimitiveTopology.TRIANGLE_FAN);
			return () -> pipeline;
		} catch (NativeException e) {
			PotentClient.LOG.error("The renderer can't use the pipeline {}: {}", description.name(), e.getMessage());
			if (STRICT) {
				throw e;
			}
			return BackendRenderPipeline.Pending.NULL;
		}
	}
	//? else
	//- @Override
	//- public CompiledRenderPipeline precompilePipeline(RenderPipeline pipeline, @Nullable ShaderSource source) {
	//- 	return this.pipelines.get(pipeline, source);
	//- }
	//-
	//- @Override
	//- public void clearPipelineCache() {
	//- 	this.pipelines.forget();
	//- }
	//-
	//- Pipelines pipelines() {
	//- 	return this.pipelines;
	//- }
	//? end

	/** The game may close things on any thread, and still draw with them until it submits. */
	void destroyLater(Command command, long handle) {
		this.closed.add(new Closed(command, handle));
	}

	void destroyWhatWasClosed() {
		Closed next;
		while ((next = this.closed.poll()) != null) {
			this.commands.destroy(next.command, next.handle);
		}
	}

	@Override
	public GpuQueryPool createTimestampQueryPool(int size) {
		return new WgpuQueryPool(this, this.library.createQueries(size), size);
	}

	//? if >=26.3
	/** How far Java's clock is ahead of the graphics card's, in nanoseconds. Only Tracy wants to know. */
	@Override
	public long getTimestampCalibrationOffset() {
		long there = this.library.time();
		return System.nanoTime() - (long) (there * (double) this.info.timestampPeriod());
	}
	//? else
	//- @Override
	//- public long getTimestampNow() {
	//- 	return this.library.time();
	//- }
	//? end

	@Override
	public List<String> getLastDebugMessages() {
		return List.copyOf(this.lastMessages);
	}

	/** Writes what the renderer has to say into the game's log. What goes wrong in every frame is there only once. */
	void reportMessages() {
		for (NativeLibrary.Told told = this.library.nextMessage(); told != null; told = this.library.nextMessage()) {
			if (this.lastMessages.size() == MESSAGES_TO_KEEP) {
				this.lastMessages.removeFirst();
			}
			this.lastMessages.add(told.text());
			if (told.number() == ERROR && STRICT) {
				throw new IllegalStateException("The renderer couldn't do everything: " + told.text());
			}
			if (!this.reported.add(told.text())) {
				continue;
			}
			switch (told.number()) {
				case ERROR -> PotentClient.LOG.error("Renderer: {}", told.text());
				case WARNING -> PotentClient.LOG.warn("Renderer: {}", told.text());
				default -> PotentClient.LOG.info("Renderer: {}", told.text());
			}
		}
	}

	@Override
	public void close() {
		TerrainCulling.offer(null);
		//? if <=26.2
		//- this.pipelines.close();
		//? end
		this.library.close();
	}
}
