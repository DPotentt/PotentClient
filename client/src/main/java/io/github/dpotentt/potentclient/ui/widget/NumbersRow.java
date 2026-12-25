package io.github.dpotentt.potentclient.ui.widget;

import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.draw.Type;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/** A few important numbers next to each other. */
public final class NumbersRow extends Row {
	private static final int GAP = 5;

	/** @param value large, with its name in small letters below it */
	public record Number(Component name, Component value) {
	}

	private final List<Number> numbers;

	public NumbersRow(List<Number> numbers) {
		super(CommonComponents.joinForNarration(numbers.stream()
				.map(number -> CommonComponents.optionNameValue(number.name, number.value)).toArray(Component[]::new)), 40);
		this.numbers = numbers;
	}

	@Override
	protected void draw(Canvas canvas, float lit) {
		int amount = this.numbers.size();
		float width = (this.getWidth() - 4f - GAP * (amount - 1)) / amount;
		float x = this.getX() + 2;
		float y = this.getY() + 2;
		for (Number number : this.numbers) {
			canvas.box(x, y, width, this.getHeight() - 5, 5, 0x14FFFFFF);
			canvas.text(Type.TITLE, canvas.fit(Type.TITLE, number.value, width - 14), x + 8, y + 13, Palette.WHITE);
			canvas.text(Type.SMALL, canvas.fit(Type.SMALL, number.name, width - 14), x + 8, y + 26, Palette.MUTED);
			x += width + GAP;
		}
	}

	@Override
	protected float drawValue(Canvas canvas, float right, float middle, float lit) {
		return right;
	}

	@Override
	public int matches(String[] words) {
		return 0;
	}

	@Override
	protected void handleCursor(GuiGraphicsExtractor graphics) {
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		return false;
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		return false;
	}

	@Override
	protected void updateWidgetNarration(NarrationElementOutput output) {
		output.add(NarratedElementType.TITLE, this.getMessage());
	}
}
