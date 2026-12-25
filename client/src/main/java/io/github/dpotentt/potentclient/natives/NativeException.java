package io.github.dpotentt.potentclient.natives;

/** Something that the library couldn't do. The text comes from Rust. */
public final class NativeException extends RuntimeException {
	private static final long serialVersionUID = 1;

	/** In the order of the numbers in {@code renderer/ffi/src/failure.rs}, which start at 1. */
	public enum Kind {
		FAILED,
		/** The graphics card stopped working. */
		LOST,
		OUT_OF_MEMORY,
		/** The window has changed. The surface works again after it was configured anew. */
		OUTDATED,
		NO_GRAPHICS_CARD,
		MISSING_FEATURES,
		/** A mistake in the library itself. */
		BUG;

		static Kind of(int number) {
			return number >= 1 && number <= values().length ? values()[number - 1] : FAILED;
		}
	}

	private final Kind kind;

	NativeException(Kind kind, String text) {
		super(text);
		this.kind = kind;
	}

	public Kind kind() {
		return this.kind;
	}
}
