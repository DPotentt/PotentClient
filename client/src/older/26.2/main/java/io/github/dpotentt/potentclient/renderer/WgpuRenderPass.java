package io.github.dpotentt.potentclient.renderer;

import com.mojang.blaze3d.IndexType;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.GpuQueryPool;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderPassBackend;
import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.textures.GpuTextureView;
import java.nio.IntBuffer;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import org.lwjgl.PointerBuffer;

/** Notes down what is drawn. The game's own code in front of this has already checked that it makes sense. */
final class WgpuRenderPass implements RenderPassBackend {
	private record Texture(GpuTextureView view, GpuSampler sampler) {
	}

	private final WgpuDevice device;
	private final Commands commands;
	private final boolean debug;
	/** What the game has given to the shaders so far, by its name. It stays for the next pipeline. */
	private final Map<String, Object> given = new HashMap<>();
	private @Nullable WgpuPipeline pipeline;
	private @Nullable GpuBuffer indices;
	private @Nullable IndexType indexType;
	private boolean indicesCountUp;
	private int groups;

	WgpuRenderPass(WgpuDevice device) {
		this.device = device;
		this.commands = device.commands();
		this.debug = device.isDebuggingEnabled();
	}

	@Override
	public void pushDebugGroup(Supplier<String> label) {
		this.groups++;
		if (this.debug) {
			WgpuCommandEncoder.withName(label, this.commands::pushGroup);
		}
	}

	@Override
	public void popDebugGroup() {
		if (this.groups == 0) {
			throw new IllegalStateException("Can't pop more debug groups than was pushed!");
		}
		this.groups--;
		if (this.debug) {
			this.commands.popGroup();
		}
	}

	@Override
	public void setPipeline(RenderPipeline pipeline) {
		WgpuPipeline ours = this.device.pipelines().get(pipeline, null);
		if (!ours.isValid()) {
			throw new IllegalStateException("Pipeline is not valid (may contain invalid shaders?)");
		}
		if (ours == this.pipeline) {
			return;
		}
		this.pipeline = ours;
		this.commands.setPipeline(ours.handle());
		ours.bindings().forEach((name, bindings) -> this.bind(bindings, this.given.get(name)));
	}

	private void bind(int[] bindings, @Nullable Object value) {
		for (int binding : bindings) {
			this.bind(binding, value);
		}
	}

	private void bind(int binding, @Nullable Object value) {
		switch (value) {
			case GpuBufferSlice(GpuBuffer buffer, long offset, long length) -> this.commands.setBuffer(binding, WgpuBuffer.handleOf(buffer), offset, length);
			case Texture(var view, var sampler) -> this.commands.setTexture(binding, WgpuTextureView.handleOf(view), WgpuSampler.handleOf(sampler));
			// Drawing without it is an error then.
			case null -> this.commands.setBuffer(binding, 0, 0, 0);
			default -> throw new IllegalArgumentException("A shader can't use " + value);
		}
	}

	private void give(String name, Object value) {
		this.given.put(name, value);
		int[] bindings = this.pipeline == null ? null : this.pipeline.bindings(name);
		if (bindings != null) {
			this.bind(bindings, value);
		}
	}

	@Override
	public void bindTexture(String name, @Nullable GpuTextureView view, @Nullable GpuSampler sampler) {
		if (view != null && sampler != null) {
			this.give(name, new Texture(view, sampler));
		} else if (view == null && sampler == null) {
			this.given.remove(name);
		} else {
			throw new IllegalArgumentException("A texture and its sampler belong together");
		}
	}

	@Override
	public void setUniform(String name, GpuBuffer value) {
		this.give(name, value.slice());
	}

	@Override
	public void setUniform(String name, GpuBufferSlice value) {
		this.give(name, value);
	}

	@Override
	public void enableScissor(int x, int y, int width, int height) {
		this.commands.setScissor(x, y, width, height);
	}

	@Override
	public void disableScissor() {
		this.commands.resetScissor();
	}

	@Override
	public void setVertexBuffer(int slot, @Nullable GpuBufferSlice slice) {
		if (slice != null) {
			this.commands.setVertexBuffer(slot, WgpuBuffer.handleOf(slice.buffer()), slice.offset(), slice.length());
		}
	}

	@Override
	public void setIndexBuffer(GpuBuffer buffer, IndexType type) {
		if (buffer != this.indices || type != this.indexType) {
			this.indices = buffer;
			this.indexType = type;
			this.indicesCountUp = ((WgpuBuffer) buffer).countsUp(type);
			this.commands.setIndexBuffer(WgpuBuffer.handleOf(buffer), type.ordinal());
		}
	}

	@Override
	public void drawIndexed(int indices, int instances, int firstIndex, int vertexOffset, int firstInstance) {
		if (this.indicesCountUp && this.pipeline != null && this.pipeline.isFan()) {
			// wgpu knows no fans, and the renderer can only make other triangles of them if there are no indices.
			this.commands.draw(indices, instances, firstIndex + vertexOffset, firstInstance);
		} else {
			this.commands.drawIndexed(indices, instances, firstIndex, vertexOffset, firstInstance);
		}
	}

	@Override
	public void multiDrawIndexed(IntBuffer draws, int instances, int firstInstance, int count) {
		this.commands.multiDrawIndexed(draws, instances, firstInstance, count);
	}

	@Override
	public void multiDrawIndexed(PointerBuffer firstIndices, IntBuffer indices, IntBuffer vertexOffsets, int count) {
		throw notOffered();
	}

	@Override
	public void drawIndexedIndirect(GpuBufferSlice draws, int count) {
		this.commands.drawIndirect(true, WgpuBuffer.handleOf(draws.buffer()), draws.offset(), count);
	}

	@Override
	public <T> void drawMultipleIndexed(Collection<RenderPass.Draw<T>> draws, @Nullable GpuBuffer usualIndices, @Nullable IndexType usualType,
			Collection<String> uniforms, T argument) {
		GpuBuffer vertices = null;
		int slot = -1;
		for (RenderPass.Draw<T> draw : draws) {
			BiConsumer<T, RenderPass.UniformUploader> tell = draw.uniformUploaderConsumer();
			if (tell != null) {
				tell.accept(argument, this::setUniform);
			}
			GpuBuffer indices = draw.indexBuffer() == null ? usualIndices : draw.indexBuffer();
			IndexType type = draw.indexType() == null ? usualType : draw.indexType();
			if (indices == null || type == null) {
				throw new IllegalArgumentException("There are no indices to draw with");
			}
			this.setIndexBuffer(indices, type);
			if (draw.vertexBuffer() != vertices || draw.slot() != slot) {
				vertices = draw.vertexBuffer();
				slot = draw.slot();
				this.setVertexBuffer(slot, vertices.slice());
			}
			this.drawIndexed(draw.indexCount(), 1, draw.firstIndex(), draw.baseVertex(), 0);
		}
	}

	@Override
	public void draw(int vertices, int instances, int firstVertex, int firstInstance) {
		this.commands.draw(vertices, instances, firstVertex, firstInstance);
	}

	@Override
	public void multiDraw(IntBuffer draws, int instances, int firstInstance, int count) {
		this.commands.multiDraw(draws, instances, firstInstance, count);
	}

	@Override
	public void multiDraw(IntBuffer firstVertices, IntBuffer vertices, int count) {
		throw notOffered();
	}

	private static UnsupportedOperationException notOffered() {
		return new UnsupportedOperationException("The device doesn't have the feature multiDrawDirectSeparate");
	}

	@Override
	public void drawIndirect(GpuBufferSlice draws, int count) {
		this.commands.drawIndirect(false, WgpuBuffer.handleOf(draws.buffer()), draws.offset(), count);
	}

	@Override
	public void writeTimestamp(GpuQueryPool pool, int index) {
		this.commands.writeTimestamp(WgpuQueryPool.handleOf(pool), index);
	}
}
