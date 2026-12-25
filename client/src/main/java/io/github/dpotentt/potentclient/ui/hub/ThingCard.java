package io.github.dpotentt.potentclient.ui.hub;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.dpotentt.potentclient.ui.Texts;
import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.draw.Motion;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.draw.Type;
import io.github.dpotentt.potentclient.ui.widget.Card;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/** An element of the HUD or another feature. Its outline says whether it is on, a click changes that, and the icon at its end opens its options. */
final class ThingCard extends Card {
	private static final int OPTIONS = 25;

	private final Thing thing;
	private final Motion shown;
	private final Motion near = new Motion(0, 0.06f);

	ThingCard(Thing thing) {
		super(thing.name());
		this.thing = thing;
		this.shown = new Motion(thing.isOn().getAsBoolean() ? 1 : 0, 0.06f);
	}

	@Override
	protected @Nullable Component explanation() {
		return this.thing.failed().getAsBoolean() ? Texts.of("hud.failed") : this.thing.explanation();
	}

	private boolean isAtOptions(double x) {
		return x >= this.getRight() - OPTIONS;
	}

	@Override
	protected boolean isValidClickButton(MouseButtonInfo button) {
		return button.isLeftMouse() || button.isRightMouse();
	}

	/** The right button opens the options, as in the editor. */
	@Override
	public void onClick(MouseButtonEvent event, boolean doubleClick) {
		(event.buttonInfo().isRightMouse() || this.isAtOptions(event.x()) ? this.thing.open() : this.thing.toggle()).run();
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (this.isActive() && event.key() == InputConstants.KEY_SPACE) {
			this.playDownSound(Minecraft.getInstance().getSoundManager());
			this.thing.toggle().run();
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	protected void press(InputWithModifiers input) {
		this.thing.open().run();
	}

	@Override
	protected void draw(Canvas canvas, float lit) {
		float on = this.shown.to(canvas, this.thing.isOn().getAsBoolean());
		this.drawFrame(canvas, lit, on);
		float middle = this.getY() + this.getHeight() / 2f;
		boolean failed = this.thing.failed().getAsBoolean();
		canvas.icon(failed ? Icon.ALERT : this.thing.icon(), this.getX() + 15, middle, 13,
				failed ? Palette.WARNING : Palette.mix(Palette.mix(Palette.FAINT, Palette.PURPLE_LIGHT, on), Palette.WHITE, lit * 0.5f));
		float end = this.getRight() - OPTIONS;
		boolean isNear = lit > 0 && this.isHovered() && this.isAtOptions(canvas.graphics().mouseX());
		canvas.fill(end, this.getY() + 7, canvas.hairline(), this.getHeight() - 14, Palette.LINE_LIT);
		canvas.icon(Icon.SLIDERS, end + OPTIONS / 2f - 0.5f, middle, 11,
				Palette.mix(Palette.MUTED, Palette.PURPLE_LIGHT, this.near.to(canvas, isNear)));
		this.drawName(canvas, Type.BODY, this.getX() + 27, end - 5, middle,
				Palette.mix(Palette.mix(Palette.MUTED, Palette.WHITE, on), Palette.WHITE, lit));
	}

	@Override
	protected void updateWidgetNarration(NarrationElementOutput output) {
		output.add(NarratedElementType.TITLE, CommonComponents.optionNameValue(this.getMessage(),
				this.thing.isOn().getAsBoolean() ? CommonComponents.OPTION_ON : CommonComponents.OPTION_OFF));
		output.add(NarratedElementType.USAGE, Texts.of("hud.card.usage"));
	}
}
