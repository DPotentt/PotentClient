package io.github.dpotentt.potentclient.renderer;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderPass;
//? if >=26.1
import com.mojang.blaze3d.systems.RenderPassBackend;
//? end
import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;

/** Notes down what is drawn. */
//? if >=26.1
final class WgpuRenderPass implements RenderPassBackend {
//? else
//- final class WgpuRenderPass implements RenderPass {
//? end
	private record Texture(GpuTextureView view, GpuSampler sampler) {
	}

	private final WgpuDevice device;
	private final WgpuCommandEncoder encoder;
	private final Commands commands;
	private final int width, height;
	private final boolean debug;
	/** What the game has given to the shaders so far, by its name. It stays for the next pipeline. */
	private final Map<String, Object> given = new HashMap<>();
	private @Nullable WgpuPipeline pipeline;
	private @Nullable GpuBuffer indices;
	private VertexFormat.@Nullable IndexType indexType;
	private boolean indicesCountUp;
	private int groups;
	private boolean closed;

	WgpuRenderPass(WgpuDevice device, WgpuCommandEncoder encoder, int width, int height) {
		this.device = device;
		this.encoder = encoder;
		this.commands = device.commands();
		this.width = width;
		this.height = height;
		this.debug = device.isDebuggingEnabled();
	}

	private void open() {
		if (this.closed) {
			throw new IllegalStateException("Can't use a closed render pass");
		}
	}

	@Override
	public void pushDebugGroup(Supplier<String> label) {
		this.open();
		this.groups++;
		if (this.debug) {
			WgpuCommandEncoder.withName(label, this.commands::pushGroup);
		}
	}

	@Override
	public void popDebugGroup() {
		this.open();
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
		this.open();
		WgpuPipeline ours = this.device.pipelines().get(pipeline, null);
		if (ours == this.pipeline) {
			return;
		}
		this.pipeline = ours;
		// With one that doesn't work, nothing is drawn, as with OpenGL.
		if (ours.isValid()) {
			this.commands.setPipeline(ours.handle());
			ours.bindings().forEach((name, bindings) -> this.bind(bindings, this.given.get(name)));
		}
	}

	private boolean canDraw() {
		this.open();
		if (this.pipeline == null) {
			throw new IllegalStateException("Can't draw without a render pipeline");
		}
		return this.pipeline.isValid();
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
		this.open();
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

	/** The game may name a part that is not in the picture. */
	@Override
	public void enableScissor(int x, int y, int width, int height) {
		int left = Math.clamp(x, 0, this.width), bottom = Math.clamp(y, 0, this.height);
		int right = Math.clamp((long) x + width, left, this.width), top = Math.clamp((long) y + height, bottom, this.height);
		this.commands.setScissor(left, bottom, right - left, top - bottom);
	}

	@Override
	public void disableScissor() {
		this.commands.resetScissor();
	}

	@Override
	public void setVertexBuffer(int slot, GpuBuffer buffer) {
		this.commands.setVertexBuffer(slot, WgpuBuffer.handleOf(buffer), 0, buffer.size());
	}

	@Override
	public void setIndexBuffer(GpuBuffer buffer, VertexFormat.IndexType type) {
		if (buffer != this.indices || type != this.indexType) {
			this.indices = buffer;
			this.indexType = type;
			this.indicesCountUp = ((WgpuBuffer) buffer).countsUp(type);
			this.commands.setIndexBuffer(WgpuBuffer.handleOf(buffer), type.ordinal());
		}
	}

	@Override
	public void drawIndexed(int vertexOffset, int firstIndex, int indices, int instances) {
		if (!this.canDraw()) {
			return;
		}
		if (this.indicesCountUp && this.pipeline != null && this.pipeline.isFan()) {
			// wgpu knows no fans, and the renderer can only make other triangles of them if there are no indices.
			this.commands.draw(indices, instances, firstIndex + vertexOffset, 0);
		} else {
			this.commands.drawIndexed(indices, instances, firstIndex, vertexOffset, 0);
		}
	}

	@Override
	public <T> void drawMultipleIndexed(Collection<RenderPass.Draw<T>> draws, @Nullable GpuBuffer usualIndices, VertexFormat.@Nullable IndexType usualType,
			Collection<String> uniforms, T argument) {
		GpuBuffer vertices = null;
		int slot = -1;
		for (RenderPass.Draw<T> draw : draws) {
			BiConsumer<T, RenderPass.UniformUploader> tell = draw.uniformUploaderConsumer();
			if (tell != null) {
				tell.accept(argument, this::setUniform);
			}
			GpuBuffer indices = draw.indexBuffer() == null ? usualIndices : draw.indexBuffer();
			VertexFormat.IndexType type = draw.indexType() == null ? usualType : draw.indexType();
			if (indices == null || type == null) {
				throw new IllegalArgumentException("There are no indices to draw with");
			}
			this.setIndexBuffer(indices, type);
			if (draw.vertexBuffer() != vertices || draw.slot() != slot) {
				vertices = draw.vertexBuffer();
				slot = draw.slot();
				this.setVertexBuffer(slot, vertices);
			}
			//? if >=26.1
			this.drawIndexed(draw.baseVertex(), draw.firstIndex(), draw.indexCount(), 1);
			//? else
			//- this.drawIndexed(0, draw.firstIndex(), draw.indexCount(), 1);
			//? end
		}
	}

	@Override
	public void draw(int firstVertex, int vertices) {
		if (this.canDraw()) {
			this.commands.draw(vertices, 1, firstVertex, 0);
		}
	}

	@Override
	public void close() {
		if (!this.closed) {
			if (this.groups > 0) {
				throw new IllegalStateException("Render pass had debug groups left open!");
			}
			this.closed = true;
			this.encoder.endPass();
		}
	}

	//? if >=26.1
	@Override
	public boolean isClosed() {
		return this.closed;
	}
	//? end
}
