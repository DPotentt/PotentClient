package io.github.dpotentt.potentclient.terrain;

/** What the game's state of a block gets as an addition: it knows its number, without looking it up in a table. */
public interface Numbered {
	int potent$number();
}
