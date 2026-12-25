package io.github.dpotentt.potentclient.terrain;

import io.github.dpotentt.potentclient.Improvements;

/** What Potent Client does for the terrain instead of the game. */
final class Terrain {
	/** Sections of the world are made in Rust. */
	static final boolean MESHER = Improvements.isChosen("mesher") || Improvements.isChosen("check");
	/** Colours of biomes are only mixed where there are several. */
	static final boolean COLOURS = Improvements.isChosen("colours");
	/** Faces that look away from the player aren't drawn. */
	static final boolean GROUPS = Improvements.isChosen("groups");
	/** The graphics card leaves out what is hidden behind something else, if the game uses our own renderer. */
	static final boolean CULLING = Improvements.isChosen("culling");
	/** The lists of what is drawn are copied together from numbers that every section has ready. */
	static final boolean LISTS = Improvements.isChosen("lists");
	/** These lists don't have the sections that are beside the picture. */
	static final boolean VIEW = Improvements.isChosen("view");
	/** For development: the game makes every section as well, and both have to be the same. */
	static final boolean CHECK = Improvements.isChosen("check");
	/** For development: tells how long sections take. */
	static final boolean TIMES = Improvements.isChosen("times") || CHECK;

	private Terrain() {
	}
}
