package io.github.dpotentt.potentclient.link;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import org.jspecify.annotations.Nullable;

/**
 * What the mod tells the launcher once the game shows its first screen. It proves that the mod was
 * loaded, and which version of it. The launcher deletes it before every start.
 *
 * @param readyMs  how long the game took from the start of Java to its first screen
 * @param graphics the graphics backend the game really uses
 * @param rendererProblem why the game doesn't use Potent Client's renderer, if that was wanted and didn't start
 */
public record Answer(
		int format, String modVersion, long readyMs, String graphics, String device, @Nullable String rendererProblem) {
	/** Replaces the file in one step, so the launcher never reads half an answer. */
	public void write(Path file) throws IOException {
		Path unfinished = file.resolveSibling(file.getFileName() + ".part");
		Files.writeString(unfinished, LaunchFile.GSON.toJson(this));
		try {
			Files.move(unfinished, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
		} catch (AtomicMoveNotSupportedException e) {
			Files.move(unfinished, file, StandardCopyOption.REPLACE_EXISTING);
		}
	}
}
