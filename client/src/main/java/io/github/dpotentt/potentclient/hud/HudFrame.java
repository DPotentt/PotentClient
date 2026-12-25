package io.github.dpotentt.potentclient.hud;

import io.github.dpotentt.potentclient.ui.draw.Canvas;

/**
 * What an element gets for every picture.
 *
 * @param canvas      where to draw; {@code canvas.graphics()} has the game's own ways to draw, such as items
 * @param partialTick how far the game is between two ticks, from 0 to 1
 * @param editing     whether it is shown in the editor. There, an element without anything to show has to show an
 *                    example, and there may be no world and no player. Without a world, the game can't make items either.
 */
public record HudFrame(Canvas canvas, float partialTick, boolean editing) {
}
