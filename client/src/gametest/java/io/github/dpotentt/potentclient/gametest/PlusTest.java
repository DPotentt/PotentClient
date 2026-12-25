package io.github.dpotentt.potentclient.gametest;

import static io.github.dpotentt.potentclient.gametest.Steps.check;

import io.github.dpotentt.potentclient.PotentClient;
import io.github.dpotentt.potentclient.feature.Features;
import io.github.dpotentt.potentclient.link.LauncherLink;
import io.github.dpotentt.potentclient.ui.menu.MainMenu;
import io.github.dpotentt.potentclient.ui.menu.Wallpaper;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import net.minecraft.client.CameraType;
import net.minecraft.network.chat.Component;

/** What Potent+ changes in the game, as the launcher tells it. */
public final class PlusTest extends GameTest {
	private static final int[] SIZE = {1280, 720, 3};

	@Override
	protected void run() {
		this.steps.size(SIZE);
		this.ownTitleScreen();
		this.damagedPicture();
		this.enterWorld();
		this.bottles();
		this.context.runOnClient(game -> game.options.setCameraType(CameraType.FIRST_PERSON));
		this.leaveWorld();
	}

	private static Path file(String name) {
		return Path.of(System.getProperty(LauncherLink.PROPERTY)).resolveSibling(name);
	}

	private static void write(String name, byte[] bytes) {
		try {
			Files.write(file(name), bytes);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	/** As if the game had just started. */
	private void startAgain() {
		this.context.runOnClient(game -> {
			Hidden.set(Wallpaper.class, null, "only", null);
			Hidden.set(Wallpaper.class, null, "asked", false);
			Hidden.set(Wallpaper.class, null, "askedForVideo", false);
		});
		this.context.setScreen(MainMenu::new);
	}

	private Object wallpaper(String field) {
		return this.context.computeOnClient(game -> {
			Object only = Hidden.get(Wallpaper.class, null, "only");
			return only == null ? null : Hidden.get(Wallpaper.class, only, field);
		});
	}

	private void ownTitleScreen() {
		BufferedImage picture = new BufferedImage(1920, 1080, BufferedImage.TYPE_INT_RGB);
		Graphics2D pen = picture.createGraphics();
		pen.setColor(new Color(0x14532D));
		pen.fillRect(0, 0, 1920, 1080);
		pen.setColor(new Color(0x4ADE80));
		pen.fillOval(1100, 200, 600, 600);
		pen.dispose();
		try {
			ImageIO.write(picture, "png", file("title-screen.png").toFile());
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		this.startAgain();
		this.context.waitFor(game -> this.shown(), 200);
		check((boolean) this.wallpaper("still"), "the player's own picture is there instead of the video");
		// It needs no thread once it is on the graphics card.
		this.context.waitFor(game -> Thread.getAllStackTraces().keySet().stream().noneMatch(thread -> thread.getName().equals("Potent Client wallpaper")), 400);
		this.context.waitTicks(20);
		this.steps.screenshot("own-title-screen", SIZE);
	}

	private boolean shown() {
		Object only = Hidden.get(Wallpaper.class, null, "only");
		return only != null && Hidden.get(Wallpaper.class, only, "texture") != null;
	}

	private void damagedPicture() {
		write("title-screen.png", new byte[] {1, 2, 3});
		this.startAgain();
		this.context.waitFor(game -> this.shown(), 400);
		check(!(boolean) this.wallpaper("still"), "the video is there if the picture can't be read");
	}

	private String name() {
		return this.context.computeOnClient(game -> Features.NAME_TAGS.above(game.player, Component.literal("Name")).getString());
	}

	private void bottles() {
		check(this.name().equals("\uE000 Name"), "the bottle is empty at first");
		String id = this.context.computeOnClient(game -> game.player.getUUID().toString().replace("-", ""));
		write("plus.json", ("{\"format\":1,\"everybody\":false,\"members\":{\"" + id + "\":\"gold\"}}").getBytes(java.nio.charset.StandardCharsets.UTF_8));
		this.context.waitFor(game -> PotentClient.link().bottles().of(game.player.getUUID()) == 7, 200);
		check(this.name().equals("\uE007 Name"), "the bottle has got its colour while the game runs");
		for (char letter = '\uE001'; letter <= '\uE008'; letter++) {
			String bottle = String.valueOf(letter);
			int width = this.context.computeOnClient(game -> game.font.width(Component.literal(bottle).withStyle(style -> style.withFont(
					new net.minecraft.network.chat.FontDescription.Resource(PotentClient.id("icons"))))));
			check(width == this.context.computeOnClient(game -> game.font.width(Component.literal("\uE000").withStyle(style -> style.withFont(
					new net.minecraft.network.chat.FontDescription.Resource(PotentClient.id("icons")))))), "the font has the bottle " + (int) letter);
		}
		this.context.runOnClient(game -> game.options.setCameraType(CameraType.THIRD_PERSON_FRONT));
		this.context.waitTicks(20);
		this.steps.screenshot("own-bottle", SIZE);
	}
}
