package io.github.dpotentt.potentclient.ui.widget;

import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.draw.Type;
import java.util.function.Supplier;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/** Something to read. The keyboard can go there as well, so that the narrator reads it. */
public final class InfoRow extends Row {
	private final Supplier<Component> value;
	private boolean cut;

	public InfoRow(Component name, Component value) {
		this(name, () -> value);
	}

	/** @param value is asked for again and again, so it may change */
	public InfoRow(Component name, Supplier<Component> value) {
		super(name, 16);
		this.value = value;
	}

	public Component value() {
		return this.value.get();
	}

	@Override
	protected float drawValue(Canvas canvas, float right, float middle, float lit) {
		Component text = this.value.get();
		float room = this.getWidth() * 0.62f;
		float width = canvas.width(Type.BODY, text);
		this.cut = width > room;
		float x = right - Math.min(width, room);
		canvas.text(Type.BODY, canvas.fit(Type.BODY, text, room), x, middle, Palette.MUTED);
		return x;
	}

	@Override
	protected @Nullable Component explanation() {
		return this.cut ? this.value.get() : super.explanation();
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
		output.add(NarratedElementType.TITLE, CommonComponents.optionNameValue(this.getMessage(), this.value.get()));
	}
}
