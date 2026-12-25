//? file >=26.4
package io.github.dpotentt.potentclient.flight.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.client.renderer.ShaderManager;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** To find out what a shader costs: the files in the folder {@code POTENT_FLIGHT_SHADERS} are used instead of the game's with the same name. */
@Mixin(ShaderManager.class)
abstract class ShaderManagerMixin {
	@Unique
	private static final @Nullable String FOLDER = System.getenv("POTENT_FLIGHT_SHADERS");

	@WrapOperation(method = {"loadShader", "loadInclude"}, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/server/packs/resources/Resource;readAllAsString()Ljava/lang/String;"))
	private static String readOther(Resource resource, Operation<String> read, @Local(argsOnly = true) Identifier location) throws IOException {
		if (FOLDER != null) {
			Path other = Path.of(FOLDER, Path.of(location.getPath()).getFileName().toString());
			if (Files.exists(other)) {
				return Files.readString(other);
			}
		}
		return read.call(resource);
	}
}
