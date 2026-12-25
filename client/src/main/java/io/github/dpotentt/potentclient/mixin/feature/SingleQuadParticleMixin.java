package io.github.dpotentt.potentclient.mixin.feature;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.github.dpotentt.potentclient.features.GreyParticles;
import io.github.dpotentt.potentclient.features.ParticleStyle;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import org.joml.Quaternionf;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** Colour and size of a particle are changed when it is drawn, because the game changes both again and again. */
@Mixin(SingleQuadParticle.class)
abstract class SingleQuadParticleMixin implements ParticleStyle.Particle {
	@Unique
	private static final String DRAWN = "extractRotatedQuad(Lnet/minecraft/client/renderer/state/level/QuadParticleRenderState;Lorg/joml/Quaternionf;FFFF)V";

	@Shadow
	protected TextureAtlasSprite sprite;

	@Unique
	private @Nullable ParticleStyle potentClient$style;
	@Unique
	private int potentClient$tint;
	/** The colour that it is drawn with now, or 0 for its own. */
	@Unique
	private int potentClient$color;

	@Override
	public void potentClient$style(ParticleStyle style) {
		this.potentClient$style = style;
	}

	@Override
	public boolean potentClient$hasStyle() {
		return this.potentClient$style != null;
	}

	@Override
	public void potentClient$tint(int color) {
		this.potentClient$tint = color;
	}

	/** Some that mods make never say what they are. */
	@Unique
	private ParticleStyle potentClient$now() {
		return this.potentClient$style == null ? ParticleStyle.of("") : this.potentClient$style;
	}

	@WrapMethod(method = DRAWN)
	private void potentClient$draw(QuadParticleRenderState state, Quaternionf rotation, float x, float y, float z, float part, Operation<Void> original) {
		int color = this.potentClient$tint != 0 ? this.potentClient$tint : ParticleStyle.any() ? this.potentClient$now().color() : 0;
		this.potentClient$color = color;
		if (color == 0) {
			original.call(state, rotation, x, y, z, part);
			return;
		}
		TextureAtlasSprite own = this.sprite;
		this.sprite = GreyParticles.of(own);
		try {
			original.call(state, rotation, x, y, z, part);
		} finally {
			this.sprite = own;
		}
	}

	@ModifyExpressionValue(method = DRAWN, at = @At(value = "INVOKE", target = "Lnet/minecraft/util/ARGB;colorFromFloat(FFFF)I"))
	private int potentClient$colour(int color) {
		return this.potentClient$color == 0 ? color : ParticleStyle.tint(color, this.potentClient$color);
	}

	@ModifyExpressionValue(method = DRAWN, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/particle/SingleQuadParticle;getQuadSize(F)F"))
	private float potentClient$size(float size) {
		return ParticleStyle.any() ? size * this.potentClient$now().size() : size;
	}
}
