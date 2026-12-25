package stranger.mixin;

import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Wants to have a look at every finished section of the world. */
@Mixin(SectionCompiler.class)
abstract class SectionCompilerMixin {
	@Unique
	private static final AtomicBoolean STRANGER$WAS_ASKED = new AtomicBoolean();

	@Inject(method = "compile", at = @At("RETURN"))
	private void look(CallbackInfoReturnable<SectionCompiler.Results> info) {
		if (STRANGER$WAS_ASKED.compareAndSet(false, true)) {
			LoggerFactory.getLogger("Stranger").info("The stranger has seen a section");
		}
	}
}
