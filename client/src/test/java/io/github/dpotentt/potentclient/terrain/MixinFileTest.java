package io.github.dpotentt.potentclient.terrain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The classes in here are never applied to anything, only their files are read. */
class MixinFileTest {
	abstract static class Injects {
		@Shadow
		abstract void needed();

		@Inject(method = {"draw", "Lsome/Type;drawMore(ILjava/lang/String;)V"}, at = @At("HEAD"))
		private void hook(CallbackInfo info) {
		}

		void own() {
		}
	}

	abstract static class Wraps {
		@WrapOperation(method = "<init>", at = @At(value = "INVOKE", target = "Lsome/Type;draw()V"))
		private void hook(Operation<Void> draw) {
		}
	}

	abstract static class Replaces {
		/** Another one. */
		@Overwrite
		void draw() {
		}
	}

	abstract static class IsVague {
		@Inject(method = "dr*", at = @At("HEAD"))
		private void hook(CallbackInfo info) {
		}
	}

	private static boolean changes(Class<?> mixin, String method) {
		return MixinFile.changes(mixin.getName(), Set.of("somethingElse", method));
	}

	@Test
	void knowsWhatIsChanged() {
		assertTrue(changes(Injects.class, "draw"));
		assertTrue(changes(Injects.class, "drawMore"));
		assertTrue(changes(Wraps.class, "<init>"));
		assertTrue(changes(Replaces.class, "draw"));
	}

	@Test
	void ignoresTheRest() {
		assertFalse(changes(Injects.class, "hold"));
		assertFalse(changes(Injects.class, "needed"));
		// Calling something doesn't change it.
		assertFalse(changes(Wraps.class, "draw"));
		assertFalse(changes(Replaces.class, "drawMore"));
	}

	@Test
	void expectsTheWorst() {
		assertTrue(changes(IsVague.class, "draw"));
		assertTrue(changes(IsVague.class, "hold"));
		assertTrue(MixinFile.changes("not.a.Mixin", Set.of("draw")));
	}

	@Test
	void findsTheFirstOne() {
		List<String> all = List.of(Wraps.class.getName(), Replaces.class.getName());
		assertEquals(Replaces.class.getName(), MixinFile.find(all, Set.of("draw")));
		assertNull(MixinFile.find(all, Set.of("hold")));
	}
}
