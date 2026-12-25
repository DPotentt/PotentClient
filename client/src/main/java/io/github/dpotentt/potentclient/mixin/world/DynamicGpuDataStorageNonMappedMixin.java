package io.github.dpotentt.potentclient.mixin.world;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import io.github.dpotentt.potentclient.terrain.BulkStorage;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.function.Consumer;
import net.minecraft.client.renderer.DynamicGpuDataStorageNonMapped;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

//? file >=26.3
/** A list that is copied into the graphics card's own memory. */
@Mixin(DynamicGpuDataStorageNonMapped.class)
abstract class DynamicGpuDataStorageNonMappedMixin implements BulkStorage {
	@Shadow
	@Final
	private int blockSize;
	@Shadow
	private GpuBuffer gpuBuffer;
	@Shadow
	private ByteBuffer cpuBuffer;
	@Shadow
	private int nextBlock;
	@Shadow
	private int capacity;

	@Shadow
	private void resizeBuffers(int newCapacity) {
		throw new AssertionError();
	}

	@Override
	public GpuBufferSlice potent$write(int entries, Consumer<IntBuffer> contents) {
		if (this.nextBlock + entries > this.capacity) {
			this.resizeBuffers(Mth.smallestEncompassingPowerOfTwo(Math.max(this.capacity + 1, entries)));
		}
		int offset = this.nextBlock * this.blockSize, bytes = entries * this.blockSize;
		ByteBuffer memory = this.cpuBuffer.slice(offset, bytes).order(ByteOrder.nativeOrder());
		contents.accept(memory.asIntBuffer());
		GpuBufferSlice place = this.gpuBuffer.slice(offset, bytes);
		RenderSystem.getDevice().createCommandEncoder().writeToBuffer(place, memory);
		this.nextBlock += entries;
		return place;
	}
}
