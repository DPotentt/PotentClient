package io.github.dpotentt.potentclient.hud.elements;

import io.github.dpotentt.potentclient.feature.Option;
import io.github.dpotentt.potentclient.feature.Options;
import io.github.dpotentt.potentclient.hud.Anchor;
import io.github.dpotentt.potentclient.hud.Spot;
import io.github.dpotentt.potentclient.ui.Texts;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;

/** Where the player is, where they look, and which biome that is. */
final class Coordinates extends TextElement {
	private final Option.Switch oneLine = this.options.onOff("one_line", false);
	private final Option.Range decimals = this.options.number("decimals", 0, 0, 3, 1, Options::whole);
	private final Option.Switch direction = this.options.onOff("direction", true);
	private final Option.Switch biome = this.options.onOff("biome", true);
	private final Option.Switch chunk = this.options.onOff("chunk", false);
	private final Option.Switch otherWorld = this.options.onOff("other_dimension", false);

	Coordinates() {
		super("coordinates", Icon.PIN, Spot.at(Anchor.TOP_LEFT, 4, 26), 50);
		this.withLook(false);
	}

	private String number(double position) {
		int decimals = this.decimals.whole();
		return decimals == 0 ? Integer.toString((int) Math.floor(position)) : String.format(Locale.ROOT, "%." + decimals + "f", position);
	}

	@Override
	protected void write(boolean example) {
		Entity entity = example ? null : this.game.getCameraEntity();
		if (!example && entity == null) {
			return;
		}
		double x = example ? 128.5 : entity.getX();
		double y = example ? 64 : entity.getY();
		double z = example ? -256.5 : entity.getZ();
		if (this.oneLine.on()) {
			this.line("xyz", this.number(x) + ", " + this.number(y) + ", " + this.number(z));
		} else {
			this.line("x", this.number(x));
			this.line("y", this.number(y));
			this.line("z", this.number(z));
		}
		if (this.chunk.on()) {
			int chunkX = (int) Math.floor(x) & 15;
			int chunkZ = (int) Math.floor(z) & 15;
			this.line("chunk", chunkX + ", " + chunkZ);
		}
		if (this.otherWorld.on()) {
			boolean nether = !example && this.game.level.dimension() == Level.NETHER;
			if (example || nether || this.game.level.dimension() == Level.OVERWORLD) {
				double factor = nether ? 8 : 0.125;
				this.line(nether ? "overworld" : "nether", (int) Math.floor(x * factor) + ", " + (int) Math.floor(z * factor));
			}
		}
		if (this.direction.on()) {
			Direction to = example ? Direction.NORTH : entity.getDirection();
			String axis = to.getAxis() == Direction.Axis.X ? "X" : "Z";
			this.line("facing", Texts.of("direction." + to.getName()).append(" " + (to.getAxisDirection() == Direction.AxisDirection.POSITIVE ? "+" : "-") + axis), 0);
		}
		if (this.biome.on()) {
			this.line("biome", example ? Component.translatable("biome.minecraft.plains") : this.biome(entity.blockPosition()), 0);
		}
	}

	private Component biome(BlockPos at) {
		return this.game.level.getBiome(at).unwrapKey()
				.<Component>map(key -> Component.translatable(key.identifier().toLanguageKey("biome"))).orElse(Texts.of("version.unknown"));
	}
}
