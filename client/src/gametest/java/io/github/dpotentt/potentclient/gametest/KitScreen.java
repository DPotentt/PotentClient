package io.github.dpotentt.potentclient.gametest;

import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Icon;
import io.github.dpotentt.potentclient.ui.draw.Paint;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.ui.draw.Type;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Every shape, icon and kind of text of the interface next to each other. */
final class KitScreen extends Screen {
	KitScreen() {
		super(Component.literal("Kit"));
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics) {
		Canvas.of(graphics).fill(0, 0, this.width, this.height, Palette.NIGHT);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		Canvas canvas = Canvas.of(graphics);
		float y = 14;
		for (Type type : Type.values()) {
			canvas.text(type, Component.literal(type.name() + " Singleplayer 144 fps"), 8, y, Palette.TEXT);
			y += canvas.lineHeight(type) + 3;
		}
		canvas.text(Type.BODY, Component.literal("Größe Łódź Настройки Ρυθμίσεις Cài đặt"), 8, y, Palette.PURPLE_LIGHT);
		canvas.text(Type.BODY, Component.literal("設定 비디오 설정 إعدادات"), 8, y + 11, Palette.PURPLE_LIGHT);

		float x = Math.max(150, this.width / 2f);
		canvas.glow(x + 8, 12, 70, 18, 6, 10, Palette.fade(Palette.PURPLE, 0.55f));
		canvas.box(x + 8, 12, 70, 18, 6, Paint.BRAND);
		canvas.textCentered(Type.STRONG, Component.literal("Done"), x + 43, 21, Palette.WHITE);
		canvas.card(x + 86, 12, 60, 18, 6, Palette.SURFACE, Palette.LINE);
		canvas.textCentered(Type.STRONG, Component.literal("Reset"), x + 116, 21, Palette.TEXT);
		canvas.card(x + 8, 38, 60, 40, 9, Palette.CARD, Palette.LINE_LIT);
		canvas.box(x + 76, 40, 20, 10, 5, Paint.BRAND);
		canvas.box(x + 87, 41, 8, 8, 4, Palette.WHITE);
		canvas.card(x + 100, 40, 20, 10, 5, Palette.SURFACE, Palette.LINE_LIT);
		canvas.hexagon(x + 84, 66, 22, Paint.of(Palette.SURFACE), Paint.of(Palette.LINE_LIT));
		canvas.icon(Icon.SLIDERS, x + 84, 66, 10, Palette.TEXT);
		canvas.hexagon(x + 106, 66, 22, Paint.BRAND, Paint.of(0));
		canvas.icon(Icon.FLASK, x + 106, 66, 11, Palette.WHITE);
		canvas.logo(x + 134, 60, 36);

		int column = 0;
		float top = 92;
		for (Icon icon : Icon.values()) {
			canvas.icon(icon, x + 14 + column * 16, top, 11, Palette.TEXT);
			if (++column == 9) {
				column = 0;
				top += 16;
			}
		}
	}
}
