package io.github.dpotentt.potentclient.renderer;

import com.mojang.renderpearl.api.textures.AddressMode;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import java.util.OptionalDouble;

final class WgpuSampler implements GpuSampler {
	/** What the game's own renderers take for "as far as it goes". */
	private static final double ALL_MIPS = 1000;

	/** Everything that makes a sampler different from others. */
	record Kind(AddressMode addressModeU, AddressMode addressModeV, FilterMode min, FilterMode mag, int anisotropy,
			OptionalDouble maxLod) {
		long create(RendererLibrary library) {
			return library.createSampler(this.addressModeU.ordinal(), this.addressModeV.ordinal(), this.min.ordinal(),
					this.mag.ordinal(), this.anisotropy, (float) this.maxLod.orElse(ALL_MIPS));
		}
	}

	private final WgpuDevice device;
	private final long handle;
	private final Kind kind;
	private boolean closed;

	WgpuSampler(WgpuDevice device, Kind kind, long handle) {
		this.device = device;
		this.kind = kind;
		this.handle = handle;
	}

	static long handleOf(GpuSampler sampler) {
		return ((WgpuSampler) sampler).handle;
	}

	@Override
	public AddressMode getAddressModeU() {
		return this.kind.addressModeU;
	}

	@Override
	public AddressMode getAddressModeV() {
		return this.kind.addressModeV;
	}

	@Override
	public FilterMode getMinFilter() {
		return this.kind.min;
	}

	@Override
	public FilterMode getMagFilter() {
		return this.kind.mag;
	}

	@Override
	public int getMaxAnisotropy() {
		return this.kind.anisotropy;
	}

	@Override
	public OptionalDouble getMaxLod() {
		return this.kind.maxLod;
	}

	//? if >=26.3
	@Override
	public boolean isClosed() {
		return this.closed;
	}
	//? end

	@Override
	public void close() {
		if (!this.closed) {
			this.closed = true;
			this.device.destroyLater(Command.DESTROY_SAMPLER, this.handle);
		}
	}
}
