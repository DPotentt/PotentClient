package io.github.dpotentt.potentclient.natives;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LibraryFileTest {
	private static final byte[] LIBRARY = {1, 2, 3};

	@TempDir
	private Path cache;

	private Path written(String checksum) throws IOException {
		Path file = this.cache.resolve(checksum).resolve("library.so").toAbsolutePath();
		LibraryFile.write(new ByteArrayInputStream(LIBRARY), file);
		return file;
	}

	@Test
	void writesTheFileAndNothingElse() throws IOException {
		Path file = this.written("ab12");
		assertArrayEquals(LIBRARY, Files.readAllBytes(file));
		try (var files = Files.list(file.getParent())) {
			assertEquals(List.of(file), files.toList());
		}
	}

	@Test
	void leavesNothingBehindIfItDoesNotWork() {
		Path file = this.cache.resolve("ab12").resolve("library.so");
		InputStream broken = new InputStream() {
			@Override
			public int read() throws IOException {
				throw new IOException("the disk is broken");
			}
		};
		assertThrows(IOException.class, () -> LibraryFile.write(broken, file));
		assertEquals(0, file.getParent().toFile().list().length);
	}

	@Test
	void removesOnlyItsOwnOldLibraries() throws IOException {
		Path old = this.written("0123");
		Path current = this.written("ab12");
		Path other = Files.writeString(Files.createDirectory(this.cache.resolve("something")).resolve("library.so"), "");
		LibraryFile.removeOthers(this.cache, current);
		assertFalse(Files.exists(old.getParent()));
		assertTrue(Files.exists(current));
		assertTrue(Files.exists(other));
	}

	@Test
	void noticesWhenSomethingHasHappenedToTheFile() throws IOException {
		// The CRC-32 of these three bytes, as every other program calculates it.
		LibraryFile.Facts facts = LibraryFile.Facts.read(new ByteArrayInputStream("ab12 55bc801d 3\n".getBytes(StandardCharsets.US_ASCII)));
		assertEquals("ab12", facts.checksum());
		Path file = this.written(facts.checksum());
		assertTrue(LibraryFile.isWhole(file, facts));
		Files.write(file, new byte[] {1, 2});
		assertFalse(LibraryFile.isWhole(file, facts), "cut off");
		Files.write(file, new byte[] {1, 2, 4});
		assertFalse(LibraryFile.isWhole(file, facts), "changed");
		// Writing it again repairs it.
		assertTrue(LibraryFile.isWhole(this.written(facts.checksum()), facts));
		Files.delete(file);
		assertFalse(LibraryFile.isWhole(file, facts), "missing");
	}
}
