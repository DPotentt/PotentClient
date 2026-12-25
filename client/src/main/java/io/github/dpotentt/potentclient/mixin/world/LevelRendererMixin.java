package io.github.dpotentt.potentclient.mixin.world;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import io.github.dpotentt.potentclient.terrain.DrawLists;
import io.github.dpotentt.potentclient.terrain.FaceGroups;
import io.github.dpotentt.potentclient.terrain.HiddenSections;
import io.github.dpotentt.potentclient.terrain.Room;
import io.github.dpotentt.potentclient.terrain.SectionNotes;
import io.github.dpotentt.potentclient.terrain.SentLists;
import io.github.dpotentt.potentclient.terrain.View;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.List;
import net.minecraft.client.renderer.DynamicGpuData;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.minecraft.client.renderer.chunk.SectionMesh;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.state.OptionsRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Util;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4fc;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Draws only those faces of a section that look towards the player, and finds the sections faster. */
@Mixin(LevelRenderer.class)
abstract class LevelRendererMixin {
	@Shadow
	@Final
	private LevelRenderState levelRenderState;
	@Shadow
	@Final
	private OptionsRenderState optionsRenderState;
	@Shadow
	@Final
	private TextureManager textureManager;
	@Shadow
	@Final
	private ObjectArrayList<SectionRenderDispatcher.RenderSection> visibleSections;
	@Shadow
	private @Nullable SectionRenderDispatcher sectionRenderDispatcher;

	/** The game itself still uses the old name of the texture here. */
	@SuppressWarnings("deprecation")
	@Inject(method = "prepareChunkRendersIndirect", at = @At("HEAD"), cancellable = true)
	private void beginLists(Matrix4fc view, boolean keepsOrder, CallbackInfoReturnable<ChunkSectionsToRender> info) {
		if (DrawLists.areUsed() && this.sectionRenderDispatcher != null) {
			GpuTextureView blocks = this.textureManager.getTexture(TextureAtlas.LOCATION_BLOCKS).textureView();
			View.look(view);
			if (DrawLists.prepare(this.sectionRenderDispatcher, this.visibleSections, this.levelRenderState.cameraRenderState.pos,
					Util.toMillis(this.optionsRenderState.chunkSectionFadeInTime), keepsOrder)) {
				info.setReturnValue(SentLists.send(RenderSystem.getDynamicUniforms().writeTerrainTransform(view, blocks.getWidth(0), blocks.getHeight(0))));
				return;
			}
		}
		HiddenSections.begin();
	}

	@Inject(method = "prepareChunkRendersIndirect", at = @At("RETURN"))
	private void prepareHiddenSections(CallbackInfoReturnable<ChunkSectionsToRender> info) {
		if (HiddenSections.areLeftOut() && info.getReturnValue() instanceof ChunkSectionsToRender.DrawIndirect sections) {
			HiddenSections.prepare(sections);
		}
	}

	@WrapOperation(method = "extractSectionDrawGroups", at = @At(value = "INVOKE", target = "Ljava/util/List;add(Ljava/lang/Object;)Z", ordinal = 0))
	private boolean noteRoom(List<DynamicGpuData.ChunkSectionInfo> sections, Object section, Operation<Boolean> add, @Local SectionMesh mesh,
			@Local ChunkSectionLayer layer) {
		if (HiddenSections.areLeftOut()) {
			//? if >=26.4
			HiddenSections.add(mesh instanceof SectionNotes notes ? notes.potent$sheet().room(layer.translucent()) : Room.UNKNOWN);
			//? else
			//- // The entry is for all layers of the section.
			//- HiddenSections.add(mesh instanceof SectionNotes notes
			//- 		? Room.unite(notes.potent$sheet().room(false), notes.potent$sheet().room(true)) : Room.UNKNOWN);
			//? end
		}
		return add.call(sections, section);
	}

	@WrapOperation(method = "extractSectionDrawGroups", at = @At(value = "INVOKE", target = "Ljava/util/List;add(Ljava/lang/Object;)Z", ordinal = 2))
	private boolean drawVisibleGroups(List<DynamicGpuData.IndexedDraw> draws, Object all, Operation<Boolean> add, @Local SectionMesh mesh,
			@Local ChunkSectionLayer layer, @Local BlockPos origin) {
		FaceGroups groups = mesh instanceof SectionNotes notes ? notes.potent$sheet().groups(layer) : null;
		if (groups == null) {
			return add.call(draws, all);
		}
		Vec3 camera = this.levelRenderState.cameraRenderState.pos;
		groups.draw(camera.x - origin.getX(), camera.y - origin.getY(), camera.z - origin.getZ(), (DynamicGpuData.IndexedDraw) all, draws);
		return true;
	}
}
