package io.github.dpotentt.potentclient.mixin;

import io.github.dpotentt.potentclient.OwnPack;
import java.util.List;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.ReloadableResourceManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Our own files are there for the game like those of a resource pack, below all the others. */
@Mixin(ReloadableResourceManager.class)
abstract class ResourceManagerMixin {
	@Shadow
	@Final
	private PackType type;

	@ModifyVariable(method = "createReload", at = @At("HEAD"), argsOnly = true)
	private List<PackResources> potentClient$ownPack(List<PackResources> packs) {
		return this.type == PackType.CLIENT_RESOURCES ? OwnPack.below(packs) : packs;
	}
}
