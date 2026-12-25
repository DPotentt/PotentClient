package io.github.dpotentt.potentclient.ui.hub;

import io.github.dpotentt.potentclient.PotentClient;
import io.github.dpotentt.potentclient.ui.draw.Picture;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.loader.api.ModContainer;
import net.minecraft.util.Util;
import org.jspecify.annotations.Nullable;

/** The icons of the mods. Each one is read in the background when it is first seen. */
final class ModIcons {
	private static final int WANTED = 128;

	private final Map<ModContainer, CompletableFuture<Optional<Picture>>> icons = new ConcurrentHashMap<>();

	/** @return nothing if the mod has no icon, or as long as it isn't read */
	@Nullable Picture of(ModContainer mod) {
		return this.icons.computeIfAbsent(mod, wanted -> CompletableFuture.supplyAsync(() -> read(wanted), Util.ioPool()))
				.getNow(Optional.empty()).orElse(null);
	}

	private static Optional<Picture> read(ModContainer mod) {
		Optional<Path> file = mod.getMetadata().getIconPath(WANTED).flatMap(mod::findPath);
		if (file.isEmpty()) {
			return Optional.empty();
		}
		try (InputStream open = Files.newInputStream(file.get())) {
			return Optional.of(Picture.read(open));
		} catch (IOException | RuntimeException e) {
			PotentClient.LOG.warn("The icon of the mod {} can't be used: {}", mod.getMetadata().getId(), e.toString());
			return Optional.empty();
		}
	}
}
