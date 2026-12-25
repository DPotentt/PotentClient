package io.github.dpotentt.potentclient.mixin.feature;

import io.github.dpotentt.potentclient.features.GreyParticles;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.renderer.texture.atlas.SpriteSource;
import net.minecraft.client.renderer.texture.atlas.SpriteSourceList;
import net.minecraft.data.AtlasIds;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Adds pictures without colours to those of the particles. */
@Mixin(SpriteSourceList.class)
abstract class SpriteSourceListMixin {
	@Shadow
	@Final
	@Mutable
	private List<SpriteSource> sources;

	@Inject(method = "load", at = @At("RETURN"))
	private static void potentClient$addGrey(ResourceManager resources, Identifier atlas, CallbackInfoReturnable<SpriteSourceList> info) {
		if (atlas.equals(AtlasIds.PARTICLES)) {
			SpriteSourceListMixin made = (SpriteSourceListMixin) (Object) info.getReturnValue();
			List<SpriteSource> more = new ArrayList<>(made.sources);
			more.add(new GreyParticles());
			made.sources = more;
		}
	}
}
