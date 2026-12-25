package io.github.dpotentt.potentclient.mixin.feature;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.dpotentt.potentclient.features.ParticleStyle;
import io.github.dpotentt.potentclient.modules.Happenings;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.particle.TerrainParticle;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Every particle comes through here. */
@Mixin(ParticleEngine.class)
abstract class ParticleEngineMixin {
	@Unique
	private static final double POTENT_CLIENT$APART = 0.08;

	/** While more of the same are made, they don't make even more. */
	@Unique
	private boolean potentClient$more;

	@Inject(method = "createParticle", at = @At("HEAD"), cancellable = true)
	private void potentClient$howMany(ParticleOptions particle, double x, double y, double z, double speedX, double speedY, double speedZ,
			CallbackInfoReturnable<Particle> info) {
		if (this.potentClient$more || !ParticleStyle.any()) {
			return;
		}
		int wanted = ParticleStyle.of(particle.getType()).howMany();
		if (wanted == 0) {
			info.setReturnValue(null);
			return;
		}
		this.potentClient$more = true;
		try {
			for (int i = 1; i < wanted; i++) {
				// Not at the same place, where they would look like one.
				ThreadLocalRandom random = ThreadLocalRandom.current();
				((ParticleEngine) (Object) this).createParticle(particle, x + random.nextGaussian() * POTENT_CLIENT$APART, y + random.nextGaussian() * POTENT_CLIENT$APART,
						z + random.nextGaussian() * POTENT_CLIENT$APART, speedX * (1 + 0.3 * i), speedY * (1 + 0.2 * i), speedZ * (1 - 0.3 * i));
			}
		} finally {
			this.potentClient$more = false;
		}
	}

	@ModifyExpressionValue(method = "createParticle", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/particle/ParticleEngine;makeParticle(Lnet/minecraft/core/particles/ParticleOptions;DDDDDD)Lnet/minecraft/client/particle/Particle;"))
	private Particle potentClient$remember(Particle made, @Local(argsOnly = true) ParticleOptions particle) {
		if (made instanceof ParticleStyle.Particle own) {
			own.potentClient$style(ParticleStyle.of(particle.getType()));
		}
		return made;
	}

	/** The game shows critical hits and totems this way. */
	@Inject(method = "createTrackingEmitter(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/core/particles/ParticleOptions;)V", at = @At("HEAD"))
	private void potentClient$surrounded(Entity entity, ParticleOptions particle, CallbackInfo info) {
		Happenings.surrounded(entity, particle);
	}

	@Inject(method = "createTrackingEmitter(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/core/particles/ParticleOptions;I)V", at = @At("HEAD"))
	private void potentClient$surroundedLong(Entity entity, ParticleOptions particle, int time, CallbackInfo info) {
		Happenings.surrounded(entity, particle);
	}

	/** The pieces of blocks that are broken have no name. */
	@Inject(method = "add", at = @At("HEAD"), cancellable = true)
	private void potentClient$takePiece(Particle particle, CallbackInfo info) {
		if (particle instanceof TerrainParticle && particle instanceof ParticleStyle.Particle own && !own.potentClient$hasStyle() && ParticleStyle.any()
				&& !ParticleStyle.takePiece(own)) {
			info.cancel();
		}
	}
}
