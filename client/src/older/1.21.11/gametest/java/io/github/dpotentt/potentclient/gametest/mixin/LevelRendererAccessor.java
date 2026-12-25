package io.github.dpotentt.potentclient.gametest.mixin;

import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import org.joml.Matrix4fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Newer versions let everybody call this. */
@Mixin(LevelRenderer.class)
public interface LevelRendererAccessor {
	@Invoker
	ChunkSectionsToRender callPrepareChunkRenders(Matrix4fc view, double x, double y, double z);
}
