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
//? if <=26.1.2
//- import net.minecraft.client.Minecraft;
//? end
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.minecraft.client.renderer.chunk.SectionMesh;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.client.renderer.texture.TextureAtlas;
//? if >=26.2
import net.minecraft.client.renderer.texture.TextureManager;
//? end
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
	private LevelRenderState levelRenderState;
	@Shadow
	@Final
	//? if >=26.2
	private TextureManager textureManager;
	//? else
	//- private Minecraft minecraft;
	//? end
	@Shadow
	@Final
	private ObjectArrayList<SectionRenderDispatcher.RenderSection> visibleSections;
	@Shadow
	private @Nullable SectionRenderDispatcher sectionRenderDispatcher;

	/** The game itself still uses the old name of the texture here. */
	@SuppressWarnings("deprecation")
	@Inject(method = "prepareChunkRenders", at = @At("HEAD"), cancellable = true)
	private void beginLists(Matrix4fc view, CallbackInfoReturnable<ChunkSectionsToRender> info) {
		if (DrawLists.areUsed() && this.sectionRenderDispatcher != null) {
			View.look(view);
			//? if <=26.1.2
			//- // Here the game also takes what has been built since the last picture.
			//- this.sectionRenderDispatcher.lock();
			//- try {
			//- 	this.sectionRenderDispatcher.uploadGlobalGeomBuffersToGPU();
			//- } finally {
			//- 	this.sectionRenderDispatcher.unlock();
			//- }
			//? end
			// The sections know themselves how long they fade in.
			if (DrawLists.prepare(this.sectionRenderDispatcher, this.visibleSections, this.levelRenderState.cameraRenderState.pos, 0, true)) {
				info.setReturnValue(SentLists.send(view, this.textureManager.getTexture(TextureAtlas.LOCATION_BLOCKS).getTextureView()));
			}
		}
	}

	@WrapOperation(method = "prepareChunkRenders", at = @At(value = "INVOKE", target = "Ljava/util/List;add(Ljava/lang/Object;)Z", ordinal = 1))
	private boolean drawVisibleGroups(List<RenderPass.Draw<GpuBufferSlice[]>> draws, Object all, Operation<Boolean> add, @Local SectionMesh mesh,
			@Local ChunkSectionLayer layer, @Local BlockPos origin) {
		FaceGroups groups = mesh instanceof SectionNotes notes ? notes.potent$sheet().groups(layer) : null;
		if (groups == null) {
			return add.call(draws, all);
		}
		Vec3 camera = this.levelRenderState.cameraRenderState.pos;
		@SuppressWarnings("unchecked")
		RenderPass.Draw<GpuBufferSlice[]> whole = (RenderPass.Draw<GpuBufferSlice[]>) all;
		groups.draw(camera.x - origin.getX(), camera.y - origin.getY(), camera.z - origin.getZ(), whole, draws);
		return true;
	}
}
