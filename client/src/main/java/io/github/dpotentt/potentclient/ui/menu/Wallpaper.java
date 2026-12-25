package io.github.dpotentt.potentclient.ui.menu;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import io.github.dpotentt.potentclient.PotentClient;
import io.github.dpotentt.potentclient.link.LauncherLink;
import io.github.dpotentt.potentclient.ui.draw.Canvas;
import io.github.dpotentt.potentclient.ui.draw.Motion;
import io.github.dpotentt.potentclient.ui.draw.Palette;
import io.github.dpotentt.potentclient.video.Mpeg1;
import java.io.IOException;
import java.io.InputStream;
import java.nio.IntBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.state.gui.BlitRenderState;
import org.joml.Matrix3x2f;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;

/**
 * The video behind the menus. A thread of its own reads it a little ahead, and only while somebody sees it: a few seconds
 * after the last menu was drawn, the thread ends and everything but the last picture is given back.
 *
 * <p>With Potent+, the player can have a picture of their own instead. The launcher puts that there as well.
 */
public final class Wallpaper {
	/** The launcher puts it next to the file through which it talks to the mod. */
	private static final String FILE = "title-screen.m1v";
	private static final String OWN = "title-screen.png";
	/** Pictures that are ready before they are needed. */
	private static final int AHEAD = 2;
	private static final long STAY_SECONDS = 4;
	private static final long APPEAR_NANOS = 500_000_000;

	private static @Nullable Wallpaper only;
	private static boolean asked;
	private static boolean askedForVideo;

	private final Path file;
	/** It is one picture, not a video. */
	private final boolean still;
	private volatile @Nullable Reader reader;
	/** Set if it can't be shown. */
	private volatile boolean broken;

	private @Nullable GpuTexture texture;
	private @Nullable TextureSetup setup;
	private int width;
	private int height;
	private long shownAt;
	private long nextAt;

	private Wallpaper(Path file, boolean still) {
		this.file = file;
		this.still = still;
	}

	private static @Nullable Wallpaper find(String name, boolean still) {
		String launch = System.getProperty(LauncherLink.PROPERTY);
		Path file = launch == null ? null : Path.of(launch).resolveSibling(name);
		return file != null && Files.isRegularFile(file) ? new Wallpaper(file, still) : null;
	}

	/** @return whether it is there; without it, something else has to be behind the menu */
	public static boolean draw(GuiGraphicsExtractor graphics, int width, int height) {
		if (!asked) {
			asked = true;
			only = find(OWN, true);
		}
		if (only == null && !askedForVideo || only != null && only.still && only.broken) {
			askedForVideo = true;
			only = find(FILE, false);
		}
		if (only == null || only.broken) {
			return false;
		}
		only.show(graphics, width, height);
		return true;
	}

	private void show(GuiGraphicsExtractor graphics, int width, int height) {
		Canvas canvas = Canvas.of(graphics);
		long now = System.nanoTime();
		if (this.texture == null || !Motion.isStill()) {
			this.advance(now);
		}
		float seen = this.texture == null ? 0 : Motion.isStill() ? 1 : Math.min(1, (float) (now - this.shownAt) / APPEAR_NANOS);
		if (seen < 1) {
			canvas.fill(0, 0, width, height, Palette.NIGHT);
		}
		if (this.setup == null) {
			return;
		}
		// It fills the screen, and what doesn't fit is cut off on both sides alike.
		float wide = Math.min(1, (float) width * this.height / (height * this.width));
		float high = Math.min(1, (float) height * this.width / (width * this.height));
		graphics.guiRenderState.addGuiElement(new BlitRenderState(GuiPipeline.TEXTURED, this.setup, new Matrix3x2f(graphics.pose()), 0, 0, width, height,
				(1 - wide) / 2, (1 + wide) / 2, (1 - high) / 2, (1 + high) / 2, Palette.fade(0xFFFFFFFF, seen), graphics.scissorStack.peek()));
	}

	private void advance(long now) {
		if (this.still && this.texture != null) {
			return;
		}
		Reader reader = this.reader;
		if (reader == null || !reader.wants(now)) {
			reader = new Reader();
			this.reader = reader;
			reader.start();
		}
		if (now < this.nextAt) {
			return;
		}
		synchronized (reader) {
			NativeImage picture = reader.ready.poll();
			if (picture == null) {
				return;
			}
			this.upload(picture, now);
			reader.free.add(picture);
		}
		// After a pause it goes on from here, and doesn't hurry after what it has missed.
		this.nextAt = now - this.nextAt > 4 * reader.nanos ? now + reader.nanos : this.nextAt + reader.nanos;
	}

	private void upload(NativeImage image, long now) {
		if (this.texture == null) {
			GpuDevice device = RenderSystem.getDevice();
			this.width = image.getWidth();
			this.height = image.getHeight();
			this.shownAt = now;
			this.texture = device.createTexture(() -> "Potent Client wallpaper", GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING, GpuFormat.RGBA8_UNORM,
					this.width, this.height, 1, 1);
			this.setup = TextureSetup.singleTexture(device.createTextureView(this.texture), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
		}
		image.writeToGpuTexture(RenderSystem.getDevice().createCommandEncoder(), this.texture);
	}

	/** Reads the pictures one after the other, and waits as long as enough of them are ready. */
	private final class Reader extends Thread {
		private final BlockingQueue<NativeImage> ready = new ArrayBlockingQueue<>(AHEAD);
		private final BlockingQueue<NativeImage> free = new ArrayBlockingQueue<>(AHEAD + 1);
		private volatile long nanos = 33_333_333;
		private long wanted = System.nanoTime();
		private boolean ended;

		private Reader() {
			super("Potent Client wallpaper");
			this.setDaemon(true);
			this.setPriority(MIN_PRIORITY);
		}

		/** Somebody looks at it. @return whether that is still in time */
		private synchronized boolean wants(long now) {
			if (!this.ended) {
				this.wanted = now;
			}
			return !this.ended;
		}

		/** @return whether nobody has looked at it for a while */
		private synchronized boolean isEnding() {
			this.ended |= System.nanoTime() - this.wanted > TimeUnit.SECONDS.toNanos(STAY_SECONDS);
			return this.ended;
		}

		private void readOne(List<NativeImage> all) throws IOException, InterruptedException {
			try (InputStream file = Files.newInputStream(Wallpaper.this.file)) {
				all.add(NativeImage.read(file));
			}
			this.ready.add(all.getFirst());
			// It comes back once it is on the graphics card.
			while (!this.isEnding() && this.free.poll(1, TimeUnit.SECONDS) == null) {
				// Nobody has drawn a menu in this second.
			}
		}

		@Override
		public void run() {
			List<NativeImage> all = new ArrayList<>();
			try {
				if (Wallpaper.this.still) {
					this.readOne(all);
					return;
				}
				Mpeg1 video = new Mpeg1(Files.readAllBytes(Wallpaper.this.file));
				this.nanos = Math.round(1e9 / video.perSecond());
				int[] line = new int[video.width()];
				for (int i = 0; i <= AHEAD; i++) {
					all.add(new NativeImage(video.width(), video.height(), false));
				}
				this.free.addAll(all);
				while (!this.isEnding()) {
					NativeImage picture = this.free.poll(1, TimeUnit.SECONDS);
					if (picture == null) {
						continue;
					}
					video.next();
					IntBuffer pixels = MemoryUtil.memIntBuffer(picture.getPointer(), video.width() * video.height());
					for (int y = 0; y < video.height(); y++) {
						video.readLine(y, line);
						pixels.put(line);
					}
					while (!this.ready.offer(picture, 1, TimeUnit.SECONDS)) {
						if (this.isEnding()) {
							break;
						}
					}
				}
			} catch (IOException | RuntimeException e) {
				PotentClient.LOG.warn("The picture or video behind the menus can't be shown", e);
				Wallpaper.this.broken = true;
			} catch (InterruptedException e) {
				// The game ends.
			} finally {
				synchronized (this) {
					this.ended = true;
					this.ready.clear();
					all.forEach(NativeImage::close);
				}
			}
		}
	}
}
