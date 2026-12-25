package io.github.dpotentt.potentclient.link;

/**
 * The launcher's settings, as it sends them.
 *
 * @param preset     the name of the preset the values match, or {@code custom}
 * @param fpsLimit   0 means unlimited
 * @param graphics   the graphics backend chosen in the launcher; what the game really uses can differ
 * @param memoryMb   the largest Java heap, in MiB
 */
public record LauncherSettings(
		String preset, int fpsLimit, boolean vsync, boolean fullscreen, String graphics, int memoryMb) {
}
