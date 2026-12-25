package io.github.dpotentt.potentclient.features;

import io.github.dpotentt.potentclient.OwnKeys;
import io.github.dpotentt.potentclient.feature.Feature;
import io.github.dpotentt.potentclient.feature.Option;
import io.github.dpotentt.potentclient.ui.Texts;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

/** Copies where the player is, to paste it somewhere else. */
public final class CopyPlace extends Feature {
	enum Form {
		/** Three numbers. */
		NUMBERS,
		/** With the names of the axes. */
		NAMED,
		/** A command that brings somebody there. */
		COMMAND
	}

	private final KeyMapping key = this.key("copy_place", OwnKeys.NONE);
	private final Option.Choice<Form> form = this.options.choice("copy_form", Form.NUMBERS);
	private final Option.Switch other = this.options.onOff("copy_other", false);
	private final Option.Switch message = this.options.onOff("say_so", true);

	public CopyPlace() {
		super("copy_place", Group.PLAYING, Icon.COPY, true);
	}

	@Override
	protected void checkKeys(Minecraft game) {
		while (this.key.consumeClick()) {
			if (this.isOn()) {
				String text = this.text(game);
				game.keyboardHandler.setClipboard(text);
				if (this.message.on()) {
					Say.above(Texts.of("say.copied", text));
				}
			}
		}
	}

	private String text(Minecraft game) {
		BlockPos at = game.player.blockPosition();
		String dimension = game.level.dimension().identifier().toString();
		if (this.form.get() == Form.COMMAND) {
			return "/execute in " + dimension + " run tp @s " + at.getX() + " " + at.getY() + " " + at.getZ();
		}
		String text = this.numbers(at.getX(), at.getY(), at.getZ());
		boolean nether = game.level.dimension() == Level.NETHER;
		if (this.other.on() && (nether || game.level.dimension() == Level.OVERWORLD)) {
			double factor = nether ? 8 : 0.125;
			text += " (" + Texts.of(nether ? "label.overworld" : "label.nether").getString() + " "
					+ this.numbers((int) Math.floor(at.getX() * factor), at.getY(), (int) Math.floor(at.getZ() * factor)) + ")";
		}
		return text;
	}

	private String numbers(int x, int y, int z) {
		return this.form.get() == Form.NAMED ? "X: " + x + " Y: " + y + " Z: " + z : x + " " + y + " " + z;
	}
}
