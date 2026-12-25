package io.github.dpotentt.potentclient.renderer;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.CompiledRenderPipeline;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.shaders.ShaderSource;
//? if >=26.1
import com.mojang.blaze3d.systems.GpuDeviceBackend;
//? else
//- import com.mojang.blaze3d.systems.GpuDevice;
//? end
import com.mojang.blaze3d.textures.AddressMode;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.textures.TextureFormat;
import io.github.dpotentt.potentclient.PotentClient;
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
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryStack;

/** The graphics card, as Minecraft wants to use it. Everything really happens in Rust, in {@code renderer/core}. */
//? if >=26.1
final class WgpuDevice implements GpuDeviceBackend {
//? else
//- final class WgpuDevice implements GpuDevice {
//? end
	/** What the game shows on its F3 screen and writes into its log and its crash reports. */
	static final String NAME = "Potent (wgpu)";
	/** For the tests: what the renderer complains about stops the game, so that no mistake goes unnoticed. */
	static final boolean STRICT = Boolean.getBoolean("potent.renderer.strict");

	private static final int MESSAGES_TO_KEEP = 20;
	private static final int ERROR = 3;
	private static final int WARNING = 2;

	/** @param command how to destroy it */
	private record Closed(Command command, long handle) {
	}

	private final RendererLibrary library;
	private final Map<String, String> about;
	private final boolean debug;
	private final Commands commands = new Commands();
	private final WgpuCommandEncoder encoder;
	private final WgpuSurface surface;
	private final Pipelines pipelines;
	private final Queue<Closed> closed = new ConcurrentLinkedQueue<>();
	private final Set<String> reported = new HashSet<>();
	private final ArrayDeque<String> lastMessages = new ArrayDeque<>();

	WgpuDevice(RendererLibrary library, ShaderSource shaders, long window) {
		this.library = library;
		this.about = library.describe().lines().map(line -> line.split("=", 2)).collect(Collectors.toMap(line -> line[0], line -> line[1]));
		this.debug = Boolean.parseBoolean(this.about.get("debug"));
		this.pipelines = new Pipelines(this, shaders);
		this.encoder = new WgpuCommandEncoder(this, this.commands);
		this.surface = new WgpuSurface(this, window);
		this.reportMessages();
	}

	RendererLibrary library() {
		return this.library;
	}

	Commands commands() {
		return this.commands;
	}

	WgpuSurface surface() {
		return this.surface;
	}

	Pipelines pipelines() {
		return this.pipelines;
	}

	private int number(String name) {
		return Integer.parseInt(this.about.get(name));
	}

	/** For the times that the graphics card notes down: how many nanoseconds are between two numbers. */
	double timestampPeriod() {
		return Double.parseDouble(this.about.get("timestamp_period"));
	}

	@Override
	public String getImplementationInformation() {
		return this.getRenderer() + " " + NAME + " " + this.getVersion() + ", " + this.getVendor();
	}

	/** The same names as in the Vulkan renderer of newer versions. */
	@Override
	public String getVendor() {
		int id = this.number("vendor");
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

	@Override
	public String getBackendName() {
		return NAME;
	}

	@Override
	public String getVersion() {
		return this.about.get("driver");
	}

	@Override
	public String getRenderer() {
		return this.about.get("name");
	}

	@Override
	public int getMaxTextureSize() {
		return this.number("max_texture_size");
	}

	@Override
	public int getUniformOffsetAlignment() {
		return this.number("uniform_alignment");
	}

	@Override
	public int getMaxSupportedAnisotropy() {
		return this.number("max_anisotropy");
	}

	@Override
	public List<String> getEnabledExtensions() {
		return List.of(this.about.get("extensions").split(","));
	}

	@Override
	public boolean isDebuggingEnabled() {
		return this.debug;
	}

	@Override
	public WgpuCommandEncoder createCommandEncoder() {
		return this.encoder;
	}

	@Override
	public GpuSampler createSampler(AddressMode addressModeU, AddressMode addressModeV, FilterMode min, FilterMode mag, int anisotropy,
			OptionalDouble maxLod) {
		WgpuSampler.Kind kind = new WgpuSampler.Kind(addressModeU, addressModeV, min, mag, anisotropy, maxLod);
		return new WgpuSampler(this, kind, kind.create(this.library));
	}

	@Override
	public GpuTexture createTexture(@Nullable Supplier<String> label, @GpuTexture.Usage int usage, TextureFormat format, int width, int height, int layers,
			int mips) {
		return this.createTexture(this.debug && label != null ? label.get() : null, usage, format, width, height, layers, mips);
	}

	@Override
	public GpuTexture createTexture(@Nullable String label, @GpuTexture.Usage int usage, TextureFormat format, int width, int height, int layers, int mips) {
		String name = this.debug && label != null ? label : "";
		long handle = this.library.createTexture(usage, Formats.of(format), width, height, layers, Math.min(mips, mostMips(width, height)), name);
		return new WgpuTexture(this, handle, usage, name, format, width, height, layers, mips);
	}

	@Override
	public GpuTextureView createTextureView(GpuTexture texture) {
		return this.createTextureView(texture, 0, texture.getMipLevels());
	}

	@Override
	public GpuTextureView createTextureView(GpuTexture texture, int firstMip, int mips) {
		WgpuTexture ours = (WgpuTexture) texture;
		// The smallest picture is a good answer for those that would be even smaller.
		int most = mostMips(texture.getWidth(0), texture.getHeight(0)), first = Math.min(firstMip, most - 1);
		return new WgpuTextureView(this, this.library.createView(ours.handle(), first, Math.min(mips, most - first)), ours, firstMip, mips);
	}

	/**
	 * How often a picture can be cut in half before nothing is left. The game may ask for more, and OpenGL doesn't mind.
	 */
	static int mostMips(int width, int height) {
		return Integer.SIZE - Integer.numberOfLeadingZeros(Math.max(width, height));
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

	@Override
	public CompiledRenderPipeline precompilePipeline(RenderPipeline pipeline, @Nullable ShaderSource source) {
		return this.pipelines.get(pipeline, source);
	}

	@Override
	public void clearPipelineCache() {
		this.pipelines.forget();
	}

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

	//? if >=26.1
	@Override
	public void setVsync(boolean isWanted) {
		this.surface.setVsync(isWanted);
	}

	@Override
	public void presentFrame() {
		this.encoder.submit();
		this.surface.present();
	}

	/** {@link Pipelines} changes the shaders so that they can go on with what OpenGL wants. */
	@Override
	public boolean isZZeroToOne() {
		return false;
	}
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
		this.pipelines.close();
		this.surface.close();
		this.library.close();
	}
}
