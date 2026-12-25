package io.github.dpotentt.potentclient.natives;

import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

/**
 * The part of Potent Client that is written in Rust: the renderer, and what builds the world's terrain. The other side is
 * {@code renderer/ffi/src}, which says what each function does. Addresses and handles are plain numbers here.
 */
@SuppressWarnings("restricted")
public final class NativeLibrary {
	/** Goes up, here and in the library, when anything changes that both have to agree on. */
	private static final int VERSION = 4;
	private static final int ROOM_FOR_TEXT = 8 * 1024;

	private static @Nullable NativeLibrary loaded;

	private final SymbolLookup symbols;
	private final MethodHandle failure;

	/** A text from the library, with the number that came with it. */
	public record Told(int number, String text) {
	}

	/** A call of a function. Whatever it returns becomes a {@code long}. */
	@FunctionalInterface
	public interface Call {
		long run() throws Throwable;
	}

	/** A function that writes a text. */
	@FunctionalInterface
	public interface Teller {
		/** Returns the length of the text in the lower half, and another number in the upper half. */
		long tell(long target, int room) throws Throwable;
	}

	private NativeLibrary(Path file) {
		this.symbols = SymbolLookup.libraryLookup(file, Arena.global());
		MethodHandle version = this.function("potent_version", JAVA_INT);
		int found = (int) run(() -> (int) version.invokeExact());
		if (found != VERSION) {
			throw new NativeException(NativeException.Kind.FAILED,
					"Potent Client's library has version " + found + ", but this mod needs version " + VERSION);
		}
		this.failure = this.function("potent_failure", JAVA_LONG, JAVA_LONG, JAVA_INT);
	}

	/**
	 * Loads the library, if nobody has done it yet.
	 *
	 * @throws IOException              if it isn't there
	 * @throws IllegalArgumentException if the operating system doesn't want to load it
	 */
	public static synchronized NativeLibrary load() throws IOException {
		if (loaded == null) {
			loaded = new NativeLibrary(LibraryFile.find());
		}
		return loaded;
	}

	/**
	 * Where the library is that makes shaders ready for the renderer. Only the mod for old versions of the game has one.
	 *
	 * @throws IOException if it isn't there
	 */
	public static Path shaderCompiler() throws IOException {
		return LibraryFile.find("shaderc");
	}

	public MethodHandle function(String name, @Nullable MemoryLayout result, MemoryLayout... parameters) {
		FunctionDescriptor type = result == null
				? FunctionDescriptor.ofVoid(parameters)
				: FunctionDescriptor.of(result, parameters);
		return Linker.nativeLinker().downcallHandle(this.symbols.findOrThrow(name), type);
	}

	public static long run(Call call) {
		try {
			return call.run();
		} catch (RuntimeException | Error problem) {
			throw problem;
		} catch (Throwable problem) {
			throw new IllegalStateException("Functions of a library don't throw this", problem);
		}
	}

	/** The reason why the last function failed on this thread. */
	public NativeException whatFailed() {
		Told told = told((target, room) -> (long) this.failure.invokeExact(target, room));
		return new NativeException(NativeException.Kind.of(told.number), told.text);
	}

	public static Told told(Teller teller) {
		try (MemoryStack stack = MemoryStack.stackPush()) {
			ByteBuffer text = stack.malloc(ROOM_FOR_TEXT);
			long result = run(() -> teller.tell(MemoryUtil.memAddress(text), text.capacity()));
			return new Told((int) (result >>> 32), MemoryUtil.memUTF8(text, (int) result));
		}
	}
}
