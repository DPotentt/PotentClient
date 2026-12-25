package io.github.dpotentt.potentclient.modules;

/** Something in a module can't be used. Our server checks everything before a player gets it, so this is rare. */
public final class ModuleException extends RuntimeException {
	private static final long serialVersionUID = 1;

	public ModuleException(String message) {
		super(message);
	}
}
