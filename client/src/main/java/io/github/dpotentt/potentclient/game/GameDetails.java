package io.github.dpotentt.potentclient.game;

import com.mojang.blaze3d.systems.RenderSystem;
//? if >=26.2
import com.mojang.renderpearl.api.device.DeviceInfo;
//? else
//- import com.mojang.blaze3d.systems.GpuDevice;
//? end
import io.github.dpotentt.potentclient.PotentClient;
import io.github.dpotentt.potentclient.link.LaunchFile;
import io.github.dpotentt.potentclient.link.LauncherLink;
import io.github.dpotentt.potentclient.link.LauncherSettings;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.SharedConstants;

/**
 * What is running.
 *
 * @param graphics the graphics backend in use, as the game calls it
 * @param device   the graphics card
 */
public record GameDetails(
		String mod, String minecraft, String loader, String java, String graphics, String device, String driver) {
	/** Only once the game has a window. */
	public static GameDetails read() {
		//? if >=26.2
		DeviceInfo device = RenderSystem.getDevice().getDeviceInfo();
		//? else
		//- GpuDevice device = RenderSystem.getDevice();
		//? end
		return new GameDetails(
				modVersion(PotentClient.ID),
				SharedConstants.getCurrentVersion().name(),
				modVersion("fabricloader"),
				System.getProperty("java.version"),
				//? if >=26.2
				device.backendName(),
				device.name(),
				device.driverInfo());
				//? else
				//- device.getBackendName(),
				//- device.getRenderer(),
				//- device.getVersion());
				//? end
	}

	public static String modVersion(String id) {
		return FabricLoader.getInstance().getModContainer(id)
				.map(mod -> mod.getMetadata().getVersion().getFriendlyString())
				.orElse("?");
	}

	/** For bug reports, so always in English. It has no player names and no file paths in it. */
	public String report(LauncherLink link) {
		StringBuilder text = new StringBuilder();
		LaunchFile launch = link.latest();
		text.append("Potent Client ").append(this.mod);
		text.append(switch (link.state()) {
			case ALONE -> " (started without its launcher)";
			case UNREADABLE -> " (its launcher is from another release)";
			case OTHER_VERSION -> " (its launcher brought " + (launch == null ? "?" : launch.modVersion()) + ")";
			case MATCHED -> " (launcher " + (launch == null ? "?" : launch.launcherVersion()) + ")";
		});
		text.append("\nMinecraft ").append(this.minecraft);
		text.append(", Fabric Loader ").append(this.loader);
		text.append(", Java ").append(this.java);
		text.append("\n").append(System.getProperty("os.name")).append(" ").append(System.getProperty("os.arch"));
		text.append("\n").append(this.graphics).append(" on ").append(this.device);
		text.append("\nDriver: ").append(this.driver);
		if (launch != null) {
			LauncherSettings settings = launch.settings();
			text.append("\nLauncher settings: ").append(settings.preset());
			text.append(settings.fpsLimit() == 0 ? ", no frame limit" : ", " + settings.fpsLimit() + " FPS at most");
			text.append(settings.vsync() ? ", VSync on" : ", VSync off");
			text.append(settings.fullscreen() ? ", fullscreen" : ", window");
			text.append(", graphics ").append(settings.graphics());
			text.append(", ").append(settings.memoryMb()).append(" MB");
		}
		return text.append("\n").toString();
	}
}
