package io.github.dpotentt.potentclient.terrain;

import static io.github.dpotentt.potentclient.natives.NativeLibrary.run;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import io.github.dpotentt.potentclient.PotentClient;
import io.github.dpotentt.potentclient.natives.NativeLibrary;
import java.io.IOException;
import java.lang.invoke.MethodHandle;
import org.jspecify.annotations.Nullable;

/**
 * The functions that build the world's terrain. The other side is {@code renderer/ffi/src/terrain.rs}, which says what each of
 * them does. Addresses and handles are plain numbers here.
 */
final class MesherLibrary {
	/** Is loaded when somebody needs it for the first time. */
	private static final class Only {
		static final @Nullable MesherLibrary LIBRARY = load();
	}

	private final NativeLibrary library;
	private final MethodHandle openTerrain;
	private final MethodHandle closeTerrain;
	private final MethodHandle learn;
	private final MethodHandle openMesher;
	private final MethodHandle make;
	private final MethodHandle write;
	private final MethodHandle group;
	private final MethodHandle room;

	private MesherLibrary() throws IOException {
		this.library = NativeLibrary.load();
		MethodHandle inputSize = this.library.function("potent_terrain_input_size", JAVA_INT);
		int size = (int) run(() -> (int) inputSize.invokeExact());
		if (size != Workspace.HEADER) {
			throw new IllegalStateException("A section is described with " + size + " bytes in Rust, but with " + Workspace.HEADER + " in Java");
		}
		this.openTerrain = this.library.function("potent_terrain_open", JAVA_LONG, JAVA_INT);
		this.closeTerrain = this.library.function("potent_terrain_close", null, JAVA_LONG);
		this.learn = this.library.function("potent_terrain_learn", JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_LONG);
		this.openMesher = this.library.function("potent_mesher_open", JAVA_LONG);
		this.make = this.library.function("potent_mesher_make", JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG);
		this.write = this.library.function("potent_mesher_write", JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG);
		this.group = this.library.function("potent_terrain_group", JAVA_INT, JAVA_LONG, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_LONG);
		this.room = this.library.function("potent_terrain_room", JAVA_INT, JAVA_LONG, JAVA_INT, JAVA_INT, JAVA_INT);
	}

	private static @Nullable MesherLibrary load() {
		try {
			return new MesherLibrary();
		} catch (IOException | RuntimeException e) {
			PotentClient.LOG.warn("Minecraft prepares the world by itself, because Potent Client's library can't be used: {}", e.toString());
			return null;
		}
	}

	/** Null if there is none that works on this computer. Then the game does everything by itself. */
	static @Nullable MesherLibrary get() {
		return Only.LIBRARY;
	}

	private long unlessFailed(long result) {
		if (result == 0) {
			throw this.library.whatFailed();
		}
		return result;
	}

	/** What is known about blocks. It begins with nothing. */
	long openTerrain() {
		return this.unlessFailed(run(() -> (long) this.openTerrain.invokeExact(Layer.CORNER)));
	}

	void closeTerrain(long terrain) {
		run(() -> {
			this.closeTerrain.invokeExact(terrain);
			return 0;
		});
	}

	void learn(long terrain, long lesson, long count) {
		this.unlessFailed(run(() -> (int) this.learn.invokeExact(terrain, lesson, count)));
	}

	/** Room for making one section after the other. It is used by one thread at a time. */
	long openMesher() {
		return this.unlessFailed(run(() -> (long) this.openMesher.invokeExact()));
	}

	void make(long mesher, long terrain, long input, long count, long made) {
		this.unlessFailed(run(() -> (int) this.make.invokeExact(mesher, terrain, input, count, made)));
	}

	void write(long mesher, long terrain, long colours, long targets) {
		this.unlessFailed(run(() -> (int) this.write.invokeExact(mesher, terrain, colours, targets)));
	}

	/** How much room a layer takes in its section. {@link Room} explains the number. */
	int room(long layer, int faces, int shapes) {
		return (int) this.unlessFailed(run(() -> (int) this.room.invokeExact(layer, faces, shapes, Layer.CORNER)));
	}

	void group(long layer, int faces, int shapes, long groups) {
		this.unlessFailed(run(() -> (int) this.group.invokeExact(layer, faces, shapes, Layer.CORNER, groups)));
	}
}
