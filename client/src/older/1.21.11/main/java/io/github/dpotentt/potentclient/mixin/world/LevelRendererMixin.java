package io.github.dpotentt.potentclient.mixin.world;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.systems.RenderPass;
import io.github.dpotentt.potentclient.terrain.DrawLists;
import io.github.dpotentt.potentclient.terrain.FaceGroups;
import io.github.dpotentt.potentclient.terrain.SectionNotes;
import io.github.dpotentt.potentclient.terrain.SentLists;
import io.github.dpotentt.potentclient.terrain.View;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.minecraft.client.renderer.chunk.SectionMesh;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4fc;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The lists of what is drawn come from {@link DrawLists}. If only the game can make them, it still draws nothing but the faces of the
 * world that look at the player.
 */
@Mixin(LevelRenderer.class)
abstract class LevelRendererMixin {
	@Shadow
	@Final
	private Minecraft minecraft;
	@Shadow
	@Final
	private ObjectArrayList<SectionRenderDispatcher.RenderSection> visibleSections;
	@Shadow
	private @Nullable SectionRenderDispatcher sectionRenderDispatcher;

	/** The game itself still uses the old name of the texture here. */
	@SuppressWarnings("deprecation")
	@Inject(method = "prepareChunkRenders", at = @At("HEAD"), cancellable = true)
	private void makeLists(Matrix4fc view, double x, double y, double z, CallbackInfoReturnable<ChunkSectionsToRender> info) {
		if (DrawLists.areUsed() && this.sectionRenderDispatcher != null) {
			View.look(view);
			// The sections know themselves how long they fade in.
			if (DrawLists.prepare(this.sectionRenderDispatcher, this.visibleSections, new Vec3(x, y, z), 0, true)) {
				info.setReturnValue(SentLists.send(view, this.minecraft.getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS).getTextureView()));
			}
		}
	}

	@WrapOperation(method = "prepareChunkRenders", at = @At(value = "INVOKE", target = "Ljava/util/List;add(Ljava/lang/Object;)Z", ordinal = 1))
	private boolean drawVisibleGroups(List<RenderPass.Draw<GpuBufferSlice[]>> draws, Object all, Operation<Boolean> add, @Local SectionMesh mesh,
			@Local ChunkSectionLayer layer, @Local BlockPos origin, @Local(argsOnly = true, ordinal = 0) double x,
			@Local(argsOnly = true, ordinal = 1) double y, @Local(argsOnly = true, ordinal = 2) double z) {
		FaceGroups groups = mesh instanceof SectionNotes notes ? notes.potent$sheet().groups(layer) : null;
		if (groups == null) {
			return add.call(draws, all);
		}
		@SuppressWarnings("unchecked")
		RenderPass.Draw<GpuBufferSlice[]> whole = (RenderPass.Draw<GpuBufferSlice[]>) all;
		groups.draw(x - origin.getX(), y - origin.getY(), z - origin.getZ(), whole, draws);
		return true;
	}
}
