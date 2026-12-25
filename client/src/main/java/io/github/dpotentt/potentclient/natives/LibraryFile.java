package io.github.dpotentt.potentclient.natives;

import io.github.dpotentt.potentclient.PotentClient;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Locale;
import java.util.zip.CRC32;
import net.fabricmc.loader.api.FabricLoader;
import org.jspecify.annotations.Nullable;

/**
 * Finds the library for this computer. It comes in the mod's jar, but the operating system can only load
 * it from a file of its own. That file stays there for the next time.
 */
final class LibraryFile {
	/** For development: the path of a library that was just built. */
	private static final String PROPERTY = "potent.renderer.library";
	private static final String NAME = "potent_client_renderer";

	/**
	 * What the build has written down about the library, so that nobody has to read all of it in the jar.
	 *
	 * @param checksum names the folder that it's in, so that every version has its own
	 * @param quick    another checksum, CRC-32, which takes about a millisecond
	 */
	record Facts(String checksum, long quick, long length) {
		static Facts read(InputStream text) throws IOException {
			String[] words = new String(text.readAllBytes(), StandardCharsets.US_ASCII).strip().split(" ");
			return new Facts(words[0], Long.parseLong(words[1], 16), Long.parseLong(words[2]));
		}
	}

	private LibraryFile() {
	}

	static Path find() throws IOException {
		String own = System.getProperty(PROPERTY);
		if (own != null) {
			return Path.of(own).toAbsolutePath();
		}
		return find(NAME);
	}

	static Path find(String library) throws IOException {
		String system = system();
		String name = system.startsWith("windows") ? library + ".dll" : "lib" + library + ".so";
		String place = "/natives/" + system + "/" + name;
		Facts facts;
		try (InputStream text = open(place + ".txt")) {
			if (text == null) {
				throw new FileNotFoundException("Potent Client has no " + name + " for this kind of computer (" + system + ")");
			}
			facts = Facts.read(text);
		}
		Path cache = FabricLoader.getInstance().getGameDir().resolve(".cache").resolve(library.equals(NAME) ? PotentClient.ID : PotentClient.ID + "-" + library);
		Path file = cache.resolve(facts.checksum).resolve(name).toAbsolutePath();
		if (!isWhole(file, facts)) {
			try (InputStream contents = open(place)) {
				if (contents == null) {
					throw new FileNotFoundException("Potent Client is missing its file " + place);
				}
				write(contents, file);
			}
			removeOthers(cache, file);
		}
		return file;
	}

	/** Whether the file is there and nothing has happened to it. If a part was missing, loading it would end the game at once. */
	static boolean isWhole(Path file, Facts facts) throws IOException {
		if (!Files.exists(file) || Files.size(file) != facts.length) {
			return false;
		}
		CRC32 checksum = new CRC32();
		ByteBuffer part = ByteBuffer.allocateDirect(1 << 16);
		try (FileChannel channel = FileChannel.open(file)) {
			while (channel.read(part) >= 0) {
				checksum.update(part.flip());
				part.clear();
			}
		}
		return checksum.getValue() == facts.quick;
	}

	/** Whatever happens meanwhile, the file is there completely or not at all. */
	static void write(InputStream library, Path file) throws IOException {
		Files.createDirectories(file.getParent());
		Path unfinished = Files.createTempFile(file.getParent(), file.getFileName().toString(), ".tmp");
		try {
			try (FileChannel channel = FileChannel.open(unfinished, StandardOpenOption.WRITE)) {
				library.transferTo(Channels.newOutputStream(channel));
				channel.force(true);
			}
			Files.move(unfinished, file, StandardCopyOption.ATOMIC_MOVE);
		} finally {
			Files.deleteIfExists(unfinished);
		}
	}

	/** Removes the libraries of earlier versions of this mod. */
	static void removeOthers(Path cache, Path current) {
		try (DirectoryStream<Path> folders = Files.newDirectoryStream(cache, "[0-9a-f]*")) {
			for (Path folder : folders) {
				if (!folder.toAbsolutePath().equals(current.getParent())) {
					Files.deleteIfExists(folder.resolve(current.getFileName()));
					Files.deleteIfExists(folder);
				}
			}
		} catch (IOException | DirectoryIteratorException e) {
			// Another game is using it, or there is something else in the folder. It can stay.
			PotentClient.LOG.debug("An old library is still there", e);
		}
	}

	private static @Nullable InputStream open(String place) {
		return LibraryFile.class.getResourceAsStream(place);
	}

	/** Like {@code linux-x86_64}. */
	private static String system() {
		String name = System.getProperty("os.name").toLowerCase(Locale.ROOT);
		String processor = System.getProperty("os.arch").toLowerCase(Locale.ROOT);
		String kind = name.startsWith("windows") ? "windows" : name.startsWith("mac") ? "macos" : name;
		return kind + "-" + switch (processor) {
			case "amd64", "x86_64" -> "x86_64";
			case "arm64", "aarch64" -> "aarch64";
			default -> processor;
		};
	}
}
