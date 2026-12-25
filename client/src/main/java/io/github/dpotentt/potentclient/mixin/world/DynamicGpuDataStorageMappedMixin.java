package io.github.dpotentt.potentclient.mixin.world;

import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import io.github.dpotentt.potentclient.terrain.BulkStorage;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.function.Consumer;
import net.minecraft.client.renderer.DynamicGpuDataStorage;
import net.minecraft.client.renderer.DynamicGpuDataStorageMapped;
import net.minecraft.client.renderer.MappableRingBuffer;
import net.minecraft.util.Mth;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

//? file >=26.3
/** A list in memory that the processor and the graphics card share. */
@Mixin(DynamicGpuDataStorageMapped.class)
abstract class DynamicGpuDataStorageMappedMixin implements BulkStorage {
	@Shadow
	@Final
	private int blockSize;
	@Shadow
	private MappableRingBuffer ringBuffer;
	@Shadow
	private int nextBlock;
	@Shadow
	private int capacity;
	@Shadow
	private DynamicGpuDataStorage.@Nullable DynamicGpuData lastData;

	@Shadow
	private void resizeBuffers(int newCapacity) {
		throw new AssertionError();
	}

	@Override
	public GpuBufferSlice potent$write(int entries, Consumer<IntBuffer> contents) {
		if (this.nextBlock + entries > this.capacity) {
			this.resizeBuffers(Mth.smallestEncompassingPowerOfTwo(Math.max(this.capacity + 1, entries)));
		}
		GpuBufferSlice place = this.ringBuffer.currentBuffer().slice((long) this.nextBlock * this.blockSize, (long) entries * this.blockSize);
		try (GpuBufferSlice.MappedView view = place.map(false, true)) {
			contents.accept(view.data().order(ByteOrder.nativeOrder()).asIntBuffer());
		}
		this.nextBlock += entries;
		this.lastData = null;
		return place;
	}
}
