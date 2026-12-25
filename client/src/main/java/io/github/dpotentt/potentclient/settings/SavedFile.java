package io.github.dpotentt.potentclient.settings;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A small JSON file with something that the player has chosen. On the disk there is always the old version or
 * the new one, never half of it. A file that can't be read is kept under another name and not simply replaced.
 *
 * @param <T> a class that Gson can read and write
 */
public final class SavedFile<T> {
	private static final Logger LOG = LoggerFactory.getLogger("Potent Client");
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

	private final Path path;
	private final int format;
	private final Class<T> type;
	private final Supplier<T> fresh;

	/**
	 * @param format goes up when older releases can't understand the file any more
	 * @param fresh  what to use as long as there is no file
	 */
	public SavedFile(Path path, int format, Class<T> type, Supplier<T> fresh) {
		this.path = path;
		this.format = format;
		this.type = type;
		this.fresh = fresh;
	}

	public T read() {
		if (Files.notExists(this.path)) {
			return this.fresh.get();
		}
		try {
			JsonObject file = JsonParser.parseString(Files.readString(this.path)).getAsJsonObject();
			JsonElement found = file.get("format");
			if (found == null || found.getAsInt() != this.format) {
				throw new JsonParseException("it has the format " + found + " instead of " + this.format);
			}
			return GSON.fromJson(file, this.type);
		} catch (IOException | RuntimeException e) {
			Path kept = this.path.resolveSibling(this.path.getFileName() + ".unreadable");
			LOG.warn("Can't read {}, so its settings start afresh. The file is kept as {}", this.path, kept.getFileName(), e);
			try {
				Files.copy(this.path, kept, StandardCopyOption.REPLACE_EXISTING);
			} catch (IOException again) {
				LOG.warn("Can't keep a copy of {}", this.path, again);
			}
			return this.fresh.get();
		}
	}

	/** @return whether it worked; if not, the reason is in the game's log */
	public boolean write(T value) {
		JsonObject file = new JsonObject();
		file.addProperty("format", this.format);
		GSON.toJsonTree(value).getAsJsonObject().asMap().forEach(file::add);
		Path unfinished = this.path.resolveSibling(this.path.getFileName() + ".new");
		try {
			Files.createDirectories(this.path.getParent());
			Files.writeString(unfinished, GSON.toJson(file) + "\n");
			try {
				Files.move(unfinished, this.path, StandardCopyOption.ATOMIC_MOVE);
			} catch (AtomicMoveNotSupportedException e) {
				Files.move(unfinished, this.path, StandardCopyOption.REPLACE_EXISTING);
			}
			return true;
		} catch (IOException e) {
			LOG.warn("Can't save {}", this.path, e);
			return false;
		}
	}
}
