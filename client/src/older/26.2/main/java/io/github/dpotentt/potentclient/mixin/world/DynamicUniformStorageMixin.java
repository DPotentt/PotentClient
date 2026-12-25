package io.github.dpotentt.potentclient.mixin.world;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import io.github.dpotentt.potentclient.terrain.BulkStorage;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.client.renderer.DynamicUniformStorage;
import net.minecraft.client.renderer.MappableRingBuffer;
import net.minecraft.util.Mth;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A list in memory that the processor and the graphics card share. */
@Mixin(DynamicUniformStorage.class)
abstract class DynamicUniformStorageMixin implements BulkStorage {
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
	private DynamicUniformStorage.@Nullable DynamicUniform lastUniform;

	/** The places in each of the buffers that take turns. They stay the same until there are larger buffers. */
	@Unique
	private final Map<GpuBuffer, GpuBufferSlice[]> potent$places = new IdentityHashMap<>();

	@Shadow
	private void resizeBuffers(int newCapacity) {
		throw new AssertionError();
	}

	@Inject(method = "resizeBuffers", at = @At("HEAD"))
	private void forgetPlaces(CallbackInfo info) {
		this.potent$places.clear();
	}

	@Override
	public Written potent$write(int entries, Contents contents) {
		if (this.nextBlock + entries > this.capacity) {
			this.resizeBuffers(Mth.smallestEncompassingPowerOfTwo(Math.max(this.capacity + 1, entries)));
		}
		GpuBuffer buffer = this.ringBuffer.currentBuffer();
		GpuBufferSlice[] places = this.potent$places.get(buffer);
		if (places == null) {
			places = new GpuBufferSlice[this.capacity];
			for (int place = 0; place < places.length; place++) {
				places[place] = buffer.slice((long) place * this.blockSize, this.blockSize);
			}
			this.potent$places.put(buffer, places);
		}
		int first = this.nextBlock;
		//? if >=26.2
		try (GpuBufferSlice.MappedView view = buffer.slice((long) first * this.blockSize, (long) entries * this.blockSize).map(false, true)) {
		//? else
		//- try (GpuBuffer.MappedView view = com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder().mapBuffer(
		//- 		buffer.slice((long) first * this.blockSize, (long) entries * this.blockSize), false, true)) {
		//? end
			contents.write(MemoryUtil.memAddress(view.data()), this.blockSize);
		}
		this.nextBlock += entries;
		this.lastUniform = null;
		return new Written(places, first);
	}
}
