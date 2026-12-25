package io.github.dpotentt.potentclient;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.chat.Component;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PathPackResources;
import net.minecraft.server.packs.repository.PackSource;

/**
 * Makes our files known to the game as a resource pack. Fabric's own library would do that, but the client works without
 * it. At the moment, only the font with the flask needs it: assets/potent-client/font/icons.json.
 */
public final class OwnPack {
	private OwnPack() {
	}

	/** @param packs that the game would load, the most important one last */
	public static List<PackResources> below(List<PackResources> packs) {
		Path assets = FabricLoader.getInstance().getModContainer(PotentClient.ID).flatMap(mod -> mod.findPath("assets")).orElse(null);
		if (assets == null) {
			PotentClient.LOG.warn("Potent Client's own files weren't found, so there is no flask next to names");
			return packs;
		}
		List<PackResources> all = new ArrayList<>(packs.size() + 1);
		all.add(new PathPackResources(new PackLocationInfo(PotentClient.ID, Component.literal("Potent Client"), PackSource.BUILT_IN, Optional.empty()),
				assets.toAbsolutePath().getParent()));
		all.addAll(packs);
		return all;
	}
}
