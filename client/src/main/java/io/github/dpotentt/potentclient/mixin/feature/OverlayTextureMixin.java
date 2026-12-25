package io.github.dpotentt.potentclient.mixin.feature;

import com.mojang.blaze3d.platform.NativeImage;
//? if >=26.4
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
//? end
import io.github.dpotentt.potentclient.feature.Features;
import io.github.dpotentt.potentclient.features.HitColor;
//? if <=26.3
//- import net.minecraft.client.renderer.texture.DynamicTexture;
//? end
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
//? if >=26.4
import org.spongepowered.asm.mixin.Mutable;
//? end
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The game's small picture with the colours of hits (above) and flashes (below). */
@Mixin(OverlayTexture.class)
abstract class OverlayTextureMixin implements HitColor.Texture {
	//? if >=26.4
	@Shadow
	@Final
	@Mutable
	private GpuTextureView textureView;
	//? else
	//- @Shadow
	//- @Final
	//- private DynamicTexture texture;
	//? end

	@Inject(method = "<init>", at = @At("RETURN"))
	private void potentClient$start(CallbackInfo info) {
		if (Features.HIT_COLOR.isOn()) {
			this.potentClient$paint(Features.HIT_COLOR.forTheGame());
		}
	}

	@Override
	public void potentClient$paint(int color) {
		//? if >=26.4
		try (NativeImage pixels = new NativeImage(16, 16, false)) {
			for (int y = 0; y < 16; y++) {
				for (int x = 0; x < 16; x++) {
					pixels.setPixel(x, y, y < 8 ? color : (int) ((1 - x / 15f * 0.75f) * 255) << 24 | 0xFFFFFF);
				}
			}
			// The game has closed its texture for writing, so there is a new one.
			GpuDevice device = RenderSystem.getDevice();
			GpuTexture texture = device.createTexture(() -> "Entity Color Overlay", GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
					GpuFormat.RGBA8_UNORM, 16, 16, 1, 1);
			GpuTextureView before = this.textureView;
			this.textureView = device.createTextureView(texture);
			pixels.writeToGpuTexture(device.createCommandEncoder(), texture);
			texture.close();
			before.close();
		}
		//? else
		//- NativeImage pixels = this.texture.getPixels();
		//- for (int y = 0; y < 8; y++) {
		//- 	for (int x = 0; x < 16; x++) {
		//- 		pixels.setPixel(x, y, color);
		//- 	}
		//- }
		//- this.texture.upload();
		//? end
	}
}
