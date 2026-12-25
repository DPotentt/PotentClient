package io.github.dpotentt.potentclient.terrain;

import io.github.dpotentt.potentclient.terrain.ViewLists.Batch;
import io.github.dpotentt.potentclient.terrain.ViewLists.Lists;
import io.github.dpotentt.potentclient.terrain.ViewLists.Part;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
//? if >=26.2
import net.minecraft.client.renderer.state.OptionsRenderState;
//? end
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector4f;

/** Looks at the visible sections from random places, and compares what we would draw of them with what the game would. */
public final class RandomViews {
	/** How many parts were compared, how many of them were left out because they are beside a picture, and the most batches of one view. */
	public static int parts, beside, batches;

	private RandomViews() {
	}

	private static LevelRenderState levelState(Minecraft game) {
		//? if >=26.1
		return game.gameRenderer.gameRenderState().levelRenderState;
		//? else
		//- return game.gameRenderer.getLevelRenderState();
		//? end
	}

	public static void check(Minecraft game, Random random, int views) {
		CameraRenderState camera = levelState(game).cameraRenderState;
		//? if >=26.2
		OptionsRenderState options = game.gameRenderer.gameRenderState().optionsRenderState;
		//? end
		SectionRenderDispatcher dispatcher = game.levelRenderer.sectionRenderDispatcher();
		Vec3 place = camera.pos;
		//? if >=26.2
		double fade = options.chunkSectionFadeInTime;
		//? end
		try {
			// Otherwise it matters when somebody looks.
			//? if >=26.2
			options.chunkSectionFadeInTime = 0;
			//? end
			//? if <=26.2
			//- game.levelRenderer.visibleSections().forEach(section -> section.setFadeDuration(0));
			//? end
			for (int view = 0; view < views; view++) {
				//? if >=26.3
				boolean keepsOrder = random.nextBoolean();
				//? else
				//- boolean keepsOrder = true;
				//? end
				camera.pos = place.add(random.nextGaussian() * 50, random.nextGaussian() * 30, random.nextGaussian() * 50);
				Lists theirs = ViewLists.theirs(game.levelRenderer, keepsOrder);
				// The game draws sections that are beside the picture as well.
				View.forget();
				Runnable collect = () -> DrawLists.collect(dispatcher, game.levelRenderer.visibleSections(), camera.pos, 0, keepsOrder);
				collect.run();
				Lists ours = ViewLists.ours();
				compare(theirs, ours, "seen from " + camera.pos + (keepsOrder ? ", sorted" : ""));
				parts += ours.layers().values().stream().flatMap(List::stream).mapToInt(batch -> batch.parts().size()).sum();
				batches = Math.max(batches, ours.layers().values().stream().mapToInt(List::size).sum());
				if (View.IS_USED) {
					Matrix4f projection = new Matrix4f().setPerspective(0.5F + random.nextFloat(), 0.5F + 2 * random.nextFloat(), 2000, 0.05F, true);
					Matrix4f rotation = new Matrix4f().rotateX(random.nextFloat() * 3 - 1.5F).rotateY(random.nextFloat() * 6.3F);
					View.look(projection, rotation);
					collect.run();
					lookBeside(ours, ViewLists.ours(), keepsOrder, projection.mul(rotation), camera.pos, sheets(game.levelRenderer));
				}
			}
		} finally {
			camera.pos = place;
			//? if >=26.2
			options.chunkSectionFadeInTime = fade;
			//? end
		}
	}

	private static Map<BlockPos, SectionSheet> sheets(LevelRenderer renderer) {
		Map<BlockPos, SectionSheet> sheets = new HashMap<>();
		for (SectionRenderDispatcher.RenderSection section : renderer.visibleSections()) {
			if (section.getSectionMesh() instanceof SectionNotes notes) {
				sheets.put(SectionPos.of(section.getSectionNode()).origin(), notes.potent$sheet());
			}
		}
		return sheets;
	}

	/** Nothing may be missing but what is beside the picture, and what is sorted stays sorted. */
	private static void lookBeside(Lists all, Lists some, boolean keepsOrder, Matrix4f picture, Vec3 camera, Map<BlockPos, SectionSheet> sheets) {
		for (ChunkSectionLayer layer : ChunkSectionLayer.values()) {
			List<Part> found = some.layers().get(layer).stream().flatMap(batch -> batch.parts().stream()).toList();
			Set<Part> drawn = new HashSet<>(found);
			List<Part> expected = new ArrayList<>();
			for (Batch batch : all.layers().get(layer)) {
				for (Part part : batch.parts()) {
					if (drawn.contains(part)) {
						expected.add(part);
						continue;
					}
					beside++;
					int room = sheets.get(new BlockPos(part.x(), part.y(), part.z())).room(layer.translucent());
					if (!isBeside(room, picture, new Vec3(part.x(), part.y(), part.z()).subtract(camera))) {
						throw new AssertionError(part + " of " + layer + " isn't drawn, but it's in the picture that is seen from " + camera);
					}
				}
			}
			if (expected.size() != found.size() || keepsOrder && layer.translucent() && !expected.equals(found)) {
				throw new AssertionError("Without what is beside the picture, " + found.size() + " parts of " + layer + " are drawn instead of "
						+ expected.size() + ", or in another order");
			}
		}
	}

	/** Whether all corners of what a section takes are on the wrong side of the same edge. */
	private static boolean isBeside(int room, Matrix4f picture, Vec3 place) {
		boolean isLeft = true, isRight = true, isAbove = true, isBelow = true;
		for (int corner = 0; corner < 8; corner++) {
			float x = (corner & 1) == 0 ? Room.low(room, 0) : Room.high(room, 0);
			float y = (corner & 2) == 0 ? Room.low(room, 1) : Room.high(room, 1);
			float z = (corner & 4) == 0 ? Room.low(room, 2) : Room.high(room, 2);
			Vector4f seen = picture.transform(new Vector4f((float) place.x + x, (float) place.y + y, (float) place.z + z, 1));
			isLeft &= seen.x < -seen.w;
			isRight &= seen.x > seen.w;
			isBelow &= seen.y < -seen.w;
			isAbove &= seen.y > seen.w;
		}
		return isLeft || isRight || isBelow || isAbove;
	}

	static void compare(Lists theirs, Lists ours, String where) {
		if (theirs.equals(ours)) {
			return;
		}
		for (ChunkSectionLayer layer : ChunkSectionLayer.values()) {
			List<Batch> expected = theirs.layers().get(layer), found = ours.layers().get(layer);
			for (int batch = 0; batch < Math.min(expected.size(), found.size()); batch++) {
				List<Part> wanted = expected.get(batch).parts(), drawn = found.get(batch).parts();
				for (int part = 0; part < Math.min(wanted.size(), drawn.size()); part++) {
					if (!wanted.get(part).equals(drawn.get(part))) {
						throw new AssertionError("Part " + part + " of " + layer + " is " + drawn.get(part) + " instead of " + wanted.get(part) + ", " + where);
					}
				}
				if (wanted.size() != drawn.size()) {
					throw new AssertionError(drawn.size() + " instead of " + wanted.size() + " parts of " + layer + ", " + where);
				}
			}
			if (!expected.equals(found)) {
				throw new AssertionError(found.size() + " batches of " + layer + " aren't the " + expected.size() + " that they should be, " + where);
			}
		}
		throw new AssertionError(ours.mostIndices() + " indices instead of " + theirs.mostIndices() + ", " + where);
	}
}
