//? file >=26.3
package io.github.dpotentt.potentclient.renderer;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

//? if >=26.4
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
//? else
//- import com.mojang.renderpearl.backend.api.BackendRenderPipeline;
//? end

/**
 * Writes pipelines into files, exactly as Rust gets them, so that the renderer can be tested with all of them without
 * starting the game. The files contain Mojang's shaders: they stay on this computer and never go into the repository.
 */
public final class PipelineRecorder {
	private PipelineRecorder() {
	}

	public static void record(final Path folder, final CompiledRenderPipeline.CreateInfo pipeline) {
		try (PacketWriter written = PipelineWriter.write(pipeline)) {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			digest.update(written.written());
			String name = pipeline.name().replaceAll("[^a-z0-9_]+", "-") + "-" + HexFormat.of().formatHex(digest.digest(), 0, 4);
			Files.createDirectories(folder);
			try (FileChannel file = FileChannel.open(folder.resolve(name + ".pipeline"), StandardOpenOption.CREATE, StandardOpenOption.WRITE,
					StandardOpenOption.TRUNCATE_EXISTING)) {
				file.write(written.written());
			}
		} catch (IOException problem) {
			throw new UncheckedIOException(problem);
		} catch (NoSuchAlgorithmException problem) {
			throw new IllegalStateException(problem);
		}
	}
}
