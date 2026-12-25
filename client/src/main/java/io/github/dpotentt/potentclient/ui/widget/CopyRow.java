package io.github.dpotentt.potentclient.ui.widget;

import io.github.dpotentt.potentclient.ui.Texts;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.network.chat.Component;

/** Copies a text, and says so for a moment. */
public final class CopyRow extends ActionRow {
	private static final int TICKS = 40;

	private final Component name;
	private int copiedFor;

	public CopyRow(Component name, Component hint, Supplier<String> text) {
		super(name, Icon.COPY, input -> Minecraft.getInstance().keyboardHandler.setClipboard(text.get()));
		this.name = name;
		this.hint(hint);
	}

	@Override
	protected void press(InputWithModifiers input) {
		super.press(input);
		this.copiedFor = TICKS;
		this.setMessage(Texts.of("version.copied"));
	}

	@Override
	public void tick() {
		if (this.copiedFor > 0 && --this.copiedFor == 0) {
			this.setMessage(this.name);
		}
	}
}
