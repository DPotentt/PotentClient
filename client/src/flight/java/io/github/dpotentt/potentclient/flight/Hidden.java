//? file >=26.4
package io.github.dpotentt.potentclient.flight;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.textures.GpuTexture;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.SectionMesh;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.BlockPos;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.jspecify.annotations.Nullable;

/**
 * Finds out how much of the terrain is drawn although something in front of it hides it completely. That's what a renderer could
 * save if it asked the depth of the picture before it draws a section.
 */
public final class Hidden {
	static final boolean IS_WANTED = System.getenv("POTENT_FLIGHT_HIDDEN") != null;
	/** Plants don't stand exactly in the middle of their blocks. */
	private static final float MARGIN = 0.25F;
	private static final float NEAR = 0.05F;

	private static @Nullable String wanted;

	/** Where something may be, relative to the camera, and how many faces it has. */
	private record Box(float[] from, float[] to, long faces) {
	}

	private record Picture(float[] depths, int width, int height) {
		/** The farthest depth in there. The far end is 0, so that is the least. */
		float farthest(int fromX, int toX, int fromY, int toY) {
			float farthest = Float.MAX_VALUE;
			for (int y = Math.max(fromY, 0); y <= Math.min(toY, this.height - 1); y++) {
				for (int x = Math.max(fromX, 0); x <= Math.min(toX, this.width - 1); x++) {
					farthest = Math.min(farthest, this.depths[x + y * this.width]);
				}
			}
			return farthest;
		}

		/** Half the size. Each of its points is the farthest of the four. */
		Picture half() {
			int width = Math.max((this.width + 1) / 2, 1), height = Math.max((this.height + 1) / 2, 1);
			float[] depths = new float[width * height];
			for (int y = 0; y < height; y++) {
				for (int x = 0; x < width; x++) {
					depths[x + y * width] = this.farthest(x * 2, x * 2 + 1, y * 2, y * 2 + 1);
				}
			}
			return new Picture(depths, width, height);
		}
	}

	private Hidden() {
	}

	static void ask(String name) {
		wanted = name;
	}

	/** Called when the world is drawn, but not yet the hand, for which the depth is cleared. */
	public static void afterWorld(LevelRenderer renderer, CameraRenderState camera, @Nullable ClientLevel level, RenderTarget target) {
		String name = wanted;
		GpuTexture depth = target.getDepthTexture();
		if (name == null || level == null || depth == null) {
			return;
		}
		wanted = null;
		Matrix4f matrix = new Matrix4f(camera.projectionMatrix).mul(camera.viewRotationMatrix);
		List<Box> whole = new ArrayList<>(), tight = new ArrayList<>();
		for (SectionRenderDispatcher.RenderSection section : renderer.visibleSections()) {
			SectionMesh mesh = section.getSectionMesh();
			long faces = 0;
			for (ChunkSectionLayer layer : ChunkSectionLayer.values()) {
				SectionMesh.SectionDraw draw = layer.translucent() ? null : mesh.getSectionDraw(layer);
				faces += draw == null ? 0 : draw.indexCount() / 6;
			}
			if (faces > 0) {
				BlockPos origin = section.getRenderOrigin();
				float[] from = {(float) (origin.getX() - camera.pos.x), (float) (origin.getY() - camera.pos.y), (float) (origin.getZ() - camera.pos.z)};
				whole.add(new Box(from, new float[] {from[0] + 16, from[1] + 16, from[2] + 16}, faces));
				tight.add(blocks(level, origin, from, faces));
			}
		}
		int width = target.width, height = target.height;
		GpuBuffer buffer = RenderSystem.getDevice().createBuffer(() -> "Depth", 9, (long) width * height * Float.BYTES);
		RenderSystem.getDevice().createCommandEncoder().copyTextureToBuffer(depth, buffer, 0, 0);
		RenderSystem.queueFencedTask(() -> {
			Picture picture = new Picture(new float[width * height], width, height);
			try (GpuBufferSlice.MappedView view = buffer.map(true, false)) {
				view.data().asFloatBuffer().get(picture.depths);
			}
			buffer.close();
			List<Picture> pyramid = new ArrayList<>(List.of(picture));
			while (pyramid.getLast().width > 1 || pyramid.getLast().height > 1) {
				pyramid.add(pyramid.getLast().half());
			}
			System.out.printf("Flight: %s, %d sections with %d faces. Hidden: whole boxes %s, with 2x2 points %s, with 4x4 points %s; tight boxes %s, "
					+ "with 2x2 points %s, with 4x4 points %s%n", name, whole.size(), whole.stream().mapToLong(Box::faces).sum(), hidden(whole, matrix, pyramid, 0),
					hidden(whole, matrix, pyramid, 2), hidden(whole, matrix, pyramid, 4), hidden(tight, matrix, pyramid, 0), hidden(tight, matrix, pyramid, 2),
					hidden(tight, matrix, pyramid, 4));
		});
	}

	/** Only where there are blocks. */
	private static Box blocks(ClientLevel level, BlockPos origin, float[] corner, long faces) {
		int[] from = {16, 16, 16}, to = {0, 0, 0};
		BlockPos.MutableBlockPos place = new BlockPos.MutableBlockPos();
		for (int i = 0; i < 4096; i++) {
			int[] block = {i & 15, i >> 4 & 15, i >> 8};
			if (!level.getBlockState(place.setWithOffset(origin, block[0], block[1], block[2])).isAir()) {
				for (int axis = 0; axis < 3; axis++) {
					from[axis] = Math.min(from[axis], block[axis]);
					to[axis] = Math.max(to[axis], block[axis] + 1);
				}
			}
		}
		float[] first = new float[3], last = new float[3];
		for (int axis = 0; axis < 3; axis++) {
			first[axis] = corner[axis] + from[axis] - MARGIN;
			last[axis] = corner[axis] + to[axis] + MARGIN;
		}
		return new Box(first, last, faces);
	}

	/**
	 * How much is hidden, in percent of the sections and of the faces.
	 *
	 * @param points how many points of a smaller picture are looked at in each direction, or 0 for all of the picture itself
	 */
	private static String hidden(List<Box> boxes, Matrix4f matrix, List<Picture> pyramid, int points) {
		long sections = 0, faces = 0, all = 0;
		for (Box box : boxes) {
			all += box.faces;
			if (isHidden(box, matrix, pyramid, points)) {
				sections++;
				faces += box.faces;
			}
		}
		return String.format("%.1f %% / %.1f %%", 100.0 * sections / boxes.size(), 100.0 * faces / all);
	}

	private static boolean isHidden(Box box, Matrix4f matrix, List<Picture> pyramid, int points) {
		Picture picture = pyramid.getFirst();
		float left = Float.MAX_VALUE, right = -Float.MAX_VALUE, bottom = Float.MAX_VALUE, top = -Float.MAX_VALUE, nearest = 0;
		for (int corner = 0; corner < 8; corner++) {
			Vector4f place = matrix.transform(new Vector4f((corner & 1) == 0 ? box.from[0] : box.to[0], (corner & 2) == 0 ? box.from[1] : box.to[1],
					(corner & 4) == 0 ? box.from[2] : box.to[2], 1));
			if (place.w < NEAR) {
				return false;
			}
			float x = (place.x / place.w * 0.5F + 0.5F) * picture.width, y = (place.y / place.w * 0.5F + 0.5F) * picture.height;
			left = Math.min(left, x);
			right = Math.max(right, x);
			bottom = Math.min(bottom, y);
			top = Math.max(top, y);
			nearest = Math.max(nearest, place.z / place.w);
		}
		int fromX = Math.max((int) Math.floor(left), 0), toX = Math.min((int) Math.floor(right), picture.width - 1);
		int fromY = Math.max((int) Math.floor(bottom), 0), toY = Math.min((int) Math.floor(top), picture.height - 1);
		if (fromX > toX || fromY > toY) {
			// It isn't in the picture at all.
			return true;
		}
		int level = 0;
		if (points > 0) {
			while ((toX >> level) - (fromX >> level) >= points || (toY >> level) - (fromY >> level) >= points) {
				level++;
			}
		}
		return pyramid.get(level).farthest(fromX >> level, toX >> level, fromY >> level, toY >> level) > nearest;
	}
}
