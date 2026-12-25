package io.github.dpotentt.potentclient;

import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.objectweb.asm.tree.ClassNode;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/** Our changes to how the game draws the world stay away if another mod does that, or if nobody wants them. Runs before any class of the game is there. */
public final class WorldMixins implements IMixinConfigPlugin {
	@Override
	public boolean shouldApplyMixin(String target, String mixin) {
		return !Improvements.areOff();
	}

	@Override
	public void onLoad(String mixinPackage) {
		if (Improvements.OTHER_RENDERER != null) {
			// The mod's own class can't be used yet, because it knows classes of the game.
			LoggerFactory.getLogger("Potent Client").info("The mod {} draws the world, so Potent Client doesn't change anything about that",
					Improvements.OTHER_RENDERER);
		}
	}

	@Override
	public @Nullable String getRefMapperConfig() {
		return null;
	}

	@Override
	public void acceptTargets(Set<String> ours, Set<String> others) {
	}

	@Override
	public @Nullable List<String> getMixins() {
		return null;
	}

	@Override
	public void preApply(String target, ClassNode code, String mixin, IMixinInfo info) {
	}

	@Override
	public void postApply(String target, ClassNode code, String mixin, IMixinInfo info) {
	}
}
