//? file >=26.1
package io.github.dpotentt.potentclient.mixin.world;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.TlsfAllocator;
import com.mojang.blaze3d.vertex.UberGpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import io.github.dpotentt.potentclient.terrain.SectionBuffer;
import io.github.dpotentt.potentclient.terrain.SectionNotes;
import java.util.Map;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** Sections of the world know where they are in this buffer, so nobody has to look it up. */
@Mixin(UberGpuBuffer.class)
abstract class UberGpuBufferMixin implements SectionBuffer {
	/** What the sections have in here, or -1 if it isn't one of their buffers. */
	@Unique
	private int potent$list = -1;

	@Shadow
	public abstract GpuBuffer getGpuBuffer(TlsfAllocator.Allocation allocation);

	@Override
	public void potent$holds(int list) {
		this.potent$list = list;
	}

	@WrapOperation(method = "uploadStagedAllocations", at = @At(value = "INVOKE",
			target = "Ljava/util/Map;put(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"))
	private Object noteDown(Map<Object, Object> places, Object section, Object place, Operation<Object> put) {
		if (this.potent$list >= 0 && section instanceof SectionNotes notes) {
			TlsfAllocator.Allocation allocation = (TlsfAllocator.Allocation) place;
			notes.potent$sheet().place(this.potent$list, this.getGpuBuffer(allocation), allocation.getOffsetFromHeap());
		}
		return put.call(places, section, place);
	}

	@WrapOperation(method = "freeAllocation", at = @At(value = "INVOKE", target = "Ljava/util/Map;remove(Ljava/lang/Object;)Ljava/lang/Object;"))
	private Object crossOut(Map<Object, Object> places, Object section, Operation<Object> remove) {
		if (this.potent$list >= 0 && section instanceof SectionNotes notes) {
			notes.potent$sheet().place(this.potent$list, null, 0);
		}
		return remove.call(places, section);
	}

	@WrapOperation(method = "close", at = @At(value = "INVOKE", target = "Ljava/util/Map;clear()V"))
	private void crossOutAll(Map<Object, Object> places, Operation<Void> clear) {
		for (Object section : places.keySet()) {
			if (this.potent$list >= 0 && section instanceof SectionNotes notes) {
				notes.potent$sheet().place(this.potent$list, null, 0);
			}
		}
		clear.call(places);
	}
}
