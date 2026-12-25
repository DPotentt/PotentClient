//? file <=26.1.2
package io.github.dpotentt.potentclient.renderer;

import io.github.dpotentt.potentclient.PotentClient;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.constantpool.MemberRefEntry;
import java.lang.classfile.constantpool.PoolEntry;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import org.jspecify.annotations.Nullable;

/**
 * Finds mods that call OpenGL themselves. Until 26.1.2 the game has nothing else, so they don't ask whether it is there. Without it, the
 * first call ends Java at once, and nothing can catch that. So our renderer has to stay away if there is such a mod.
 */
final class OpenGlMods {
	private static final byte[] MARK = "/opengl/".getBytes(StandardCharsets.US_ASCII);

	private OpenGlMods() {
	}

	/** @return the name of one of them, or nothing if there are none */
	static @Nullable String find() {
		long start = System.nanoTime();
		Optional<String> found = FabricLoader.getInstance().getAllMods().parallelStream().filter(OpenGlMods::isWorthLooking)
				.filter(OpenGlMods::callsOpenGl).findFirst().map(mod -> mod.getMetadata().getName());
		PotentClient.LOG.info("Looked for mods that need OpenGL in {} ms: {}", (System.nanoTime() - start) / 1_000_000, found.orElse("none"));
		return found.orElse(null);
	}

	/** The game's own calls are replaced by our renderer, and Fabric's parts have none. */
	private static boolean isWorthLooking(ModContainer mod) {
		String id = mod.getMetadata().getId();
		return !mod.getMetadata().getType().equals("builtin") && !id.startsWith("fabric-") && !id.equals("fabricloader") && !id.equals("mixinextras")
				&& !id.equals(PotentClient.ID);
	}

	private static boolean callsOpenGl(ModContainer mod) {
		return mod.getRootPaths().stream().anyMatch(root -> {
			try (Stream<Path> files = Files.walk(root)) {
				return files.filter(file -> file.toString().endsWith(".class")).anyMatch(OpenGlMods::isCaller);
			} catch (IOException | UncheckedIOException e) {
				PotentClient.LOG.warn("Can't look into the mod {}", mod.getMetadata().getId(), e);
				return false;
			}
		});
	}

	private static boolean isCaller(Path file) {
		try {
			return callsOpenGl(Files.readAllBytes(file));
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		} catch (IllegalArgumentException e) {
			// It isn't a class that Java could use, so nobody will call it.
			return false;
		}
	}

	/** Only calls count. A class may also mention OpenGL without using it, for example to change how the game does. */
	static boolean callsOpenGl(byte[] type) {
		if (!contains(type, MARK)) {
			return false;
		}
		return StreamSupport.stream(ClassFile.of().parse(type).constantPool().spliterator(), false).anyMatch(OpenGlMods::isCall);
	}

	private static boolean isCall(PoolEntry entry) {
		if (!(entry instanceof MemberRefEntry member) || !member.type().stringValue().startsWith("(")) {
			return false;
		}
		String owner = member.owner().asInternalName();
		String name = member.name().stringValue();
		return owner.startsWith("org/lwjgl/opengl/") && (name.startsWith("gl") || name.startsWith("ngl"))
				|| owner.equals("com/mojang/blaze3d/opengl/GlStateManager") && name.startsWith("_");
	}

	private static boolean contains(byte[] all, byte[] part) {
		for (int i = 0; i <= all.length - part.length; i++) {
			int same = 0;
			while (same < part.length && all[i + same] == part[same]) {
				same++;
			}
			if (same == part.length) {
				return true;
			}
		}
		return false;
	}
}
