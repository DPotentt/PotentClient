package io.github.dpotentt.potentclient.renderer;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.GpuQueryPool;
import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.backend.api.BackendRenderPipeline;
import com.mojang.renderpearl.backend.api.RenderPassBackend;
import com.mojang.renderpearl.util.TextureViewAndSampler;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import org.lwjgl.PointerBuffer;

/** Notes down what is drawn. The game's own code in front of this has already checked that it makes sense. */
final class WgpuRenderPass implements RenderPassBackend {
	private final Commands commands;
	private final boolean debug;
	private boolean fan;
	private boolean indicesCountUp;
	private int groups;

	WgpuRenderPass(Commands commands, boolean debug) {
		this.commands = commands;
		this.debug = debug;
	}

	//? if >=26.4
	@Override
	public void nextSubpass() {
		this.commands.nextSubpass();
	}
	//? end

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
	public void setPipeline(BackendRenderPipeline pipeline) {
		WgpuPipeline ours = (WgpuPipeline) pipeline;
		this.fan = ours.isFan();
		this.commands.setPipeline(ours.handle());
	}

	@Override
	public void setUniform(int binding, @Nullable Object value) {
		switch (value) {
			case GpuBufferSlice(GpuBuffer buffer, long offset, long length) ->
				this.commands.setBuffer(binding, WgpuBuffer.handleOf(buffer), offset, length);
			case TextureViewAndSampler(var view, var sampler) ->
				this.commands.setTexture(binding, WgpuTextureView.handleOf(view), WgpuSampler.handleOf(sampler));
			case GpuTextureView view -> this.commands.setTexture(binding, WgpuTextureView.handleOf(view), 0);
			// Drawing without it is an error then.
			case null -> this.commands.setBuffer(binding, 0, 0, 0);
			default -> throw new IllegalArgumentException("A shader can't use " + value);
		}
	}

	@Override
	public void pushConstants(ByteBuffer value) {
		this.commands.setImmediates(value);
	}

	//? if >=26.4
	@Override
	public void setViewport(int x, int y, int width, int height) {
		this.commands.setViewport(x, y, width, height);
	}
	//? end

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
		this.indicesCountUp = ((WgpuBuffer) buffer).countsUp(type);
		this.commands.setIndexBuffer(WgpuBuffer.handleOf(buffer), type.ordinal());
	}

	@Override
	public void drawIndexed(int indices, int instances, int firstIndex, int vertexOffset, int firstInstance) {
		if (this.fan && this.indicesCountUp) {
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
