package io.github.dpotentt.potentclient.mixin.feature;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import io.github.dpotentt.potentclient.feature.Features;
import net.minecraft.client.Options;
import net.minecraft.server.level.ClientInformation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** What a server is told about the player's settings. */
@Mixin(Options.class)
abstract class PlayerInformationMixin {
	@ModifyReturnValue(method = "buildPlayerInformation", at = @At("RETURN"))
	private ClientInformation potentClient$tell(ClientInformation all) {
		return new ClientInformation(all.language(), all.viewDistance(), all.chatVisibility(), all.chatColors(), Features.NAME_TAGS.tell(all.modelCustomisation()),
				all.mainHand(), all.textFilteringEnabled(), all.allowsListing(), all.particleStatus());
	}
}
