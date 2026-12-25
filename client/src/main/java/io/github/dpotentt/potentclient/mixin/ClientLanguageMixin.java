package io.github.dpotentt.potentclient.mixin;

import io.github.dpotentt.potentclient.ui.Texts;
import io.github.dpotentt.potentclient.ui.draw.Stencil;
import java.util.Map;
import net.minecraft.client.resources.language.ClientLanguage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** The game's own screens show the names of the mod's keys as well, so the game has to know them. */
@Mixin(ClientLanguage.class)
abstract class ClientLanguageMixin {
	@ModifyArg(method = "loadFrom", at = @At(value = "INVOKE", target = "Ljava/util/Map;copyOf(Ljava/util/Map;)Ljava/util/Map;"))
	private static Map<String, String> potentClient$texts(Map<String, String> texts) {
		Texts.addTo(texts);
		// This is among the first things when the game loads its resources again.
		Stencil.forget();
		return texts;
	}
}
