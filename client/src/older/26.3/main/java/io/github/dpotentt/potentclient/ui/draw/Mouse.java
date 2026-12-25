package io.github.dpotentt.potentclient.ui.draw;

import net.minecraft.client.Minecraft;

/** Where the mouse is, in the interface's own unit. Newer versions of the game know it wherever something is drawn. */
public final class Mouse {
	private static boolean hidden;

	private Mouse() {
	}

	/** The same numbers that the game calculates in GameRenderer. */
	public static int atX() {
		Minecraft game = Minecraft.getInstance();
		return hidden ? -1 : (int) game.mouseHandler.getScaledXPos(game.getWindow());
	}

	public static int atY() {
		Minecraft game = Minecraft.getInstance();
		return hidden ? -1 : (int) game.mouseHandler.getScaledYPos(game.getWindow());
	}

	/** For what is behind something else and shouldn't notice the mouse. */
	public static void without(Runnable draw) {
		boolean before = hidden;
		hidden = true;
		draw.run();
		hidden = before;
	}

	/** How far the game is between two of its steps. */
	public static float partial() {
		return Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaTicks();
	}
}
