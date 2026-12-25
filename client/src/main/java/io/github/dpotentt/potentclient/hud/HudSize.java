package io.github.dpotentt.potentclient.hud;

/** How much room an element takes in GUI pixels, before the player makes it larger or smaller. */
public record HudSize(float width, float height) {
	/** For moments in which an element has nothing to show. */
	public static final HudSize NOTHING = new HudSize(0, 0);
}
