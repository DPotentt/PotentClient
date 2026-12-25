package io.github.dpotentt.potentclient.terrain;

import com.mojang.blaze3d.vertex.CompactVectorArray;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexSorting;
import io.github.dpotentt.potentclient.PotentClient;
import java.nio.ByteBuffer;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Supplier;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;

/**
 * For development. Measures how long sections take, and compares those from Rust with those from the game: every byte has to
 * be the same, except for those that nobody has written. Fabric API writes a few more than the game itself.
 */
final class Trial {
	/** The light and the world can change while the two are at work. Then they try again, and wait longer each time. */
	private static final int ATTEMPTS = 10;
	private static final long WAIT = 20_000_000L;
	private static final int REPORTS = 20;
	private static final long PAUSE = 5_000_000_000L;
	//? if >=26.4
	/** The bytes of a corner in a shape. */
	private static final int ROW = 32;
	//? end

	private static final Trial RUST = new Trial("Rust"), GAME = new Trial("Minecraft");
	private static final AtomicLong SAME = new AtomicLong(), DIFFERENT = new AtomicLong(), REPEATED = new AtomicLong(), LEFT = new AtomicLong();
	private static final AtomicLong LAST_REPORT = new AtomicLong(System.nanoTime());

	private final String name;
	private final AtomicLong sections = new AtomicLong();
	private final AtomicLong nanoseconds = new AtomicLong();

	private Trial(String name) {
		this.name = name;
	}

	private SectionCompiler.@Nullable Results measure(Supplier<SectionCompiler.@Nullable Results> maker) {
		long start = System.nanoTime();
		SectionCompiler.Results results = maker.get();
		if (results != null) {
			this.nanoseconds.addAndGet(System.nanoTime() - start);
			this.sections.incrementAndGet();
		}
		return results;
	}

	@Override
	public String toString() {
		long sections = this.sections.get();
		return "%s made %d sections, %.1f µs each".formatted(this.name, sections, sections == 0 ? 0 : this.nanoseconds.get() / 1e3 / sections);
	}

	static SectionCompiler.Results compile(@Nullable Mesher mesher, SectionPos section, RenderSectionRegion region, VertexSorting sorting,
			SectionBufferBuilderPack builders, Supplier<SectionCompiler.Results> game) {
		SectionCompiler.Results results = Terrain.CHECK && mesher != null
				? compare(section, region, () -> mesher.compile(section, region, sorting, builders), game)
				: mesher == null ? null : RUST.measure(() -> mesher.compile(section, region, sorting, builders));
		if (results == null) {
			if (mesher != null) {
				LEFT.incrementAndGet();
			}
			results = Objects.requireNonNull(GAME.measure(game::get));
		}
		long last = LAST_REPORT.get(), now = System.nanoTime();
		if (now - last > PAUSE && LAST_REPORT.compareAndSet(last, now)) {
			PotentClient.LOG.info("Terrain: {}; {}; {} left to the game; {} the same, {} different, {} tried again", RUST, GAME, LEFT, SAME,
					DIFFERENT, REPEATED);
		}
		return results;
	}

	/** Returns null if only the game can make it. */
	private static SectionCompiler.@Nullable Results compare(SectionPos section, RenderSectionRegion region,
			Supplier<SectionCompiler.@Nullable Results> rust, Supplier<SectionCompiler.Results> game) {
		for (int attempt = 1;; attempt++) {
			SectionCompiler.Results ours = RUST.measure(rust);
			if (ours == null) {
				return null;
			}
			SectionCompiler.Results theirs = Objects.requireNonNull(GAME.measure(game::get));
			String difference = difference(ours, theirs, section, region);
			if (difference == null) {
				theirs.release();
				SAME.incrementAndGet();
				return ours;
			}
			ours.release();
			if (attempt == ATTEMPTS) {
				if (DIFFERENT.incrementAndGet() <= REPORTS) {
					PotentClient.LOG.error("Terrain: section {} {} {} is different: {}", section.x(), section.y(), section.z(), difference);
				}
				return theirs;
			}
			theirs.release();
			REPEATED.incrementAndGet();
			LockSupport.parkNanos(attempt * WAIT);
		}
	}

	/** Says what isn't the same, or null if there is nothing. */
	static @Nullable String difference(SectionCompiler.Results ours, SectionCompiler.Results theirs, SectionPos section,
			RenderSectionRegion region) {
		if (!ours.blockEntities.equals(theirs.blockEntities)) {
			return "block entities " + ours.blockEntities + " instead of " + theirs.blockEntities;
		}
		for (Direction from : Direction.values()) {
			for (Direction to : Direction.values()) {
				if (ours.visibilitySet.visibilityBetween(from, to) != theirs.visibilitySet.visibilityBetween(from, to)) {
					return "one can" + (ours.visibilitySet.visibilityBetween(from, to) ? "'t" : "") + " look from " + from + " to " + to;
				}
			}
		}
		for (ChunkSectionLayer layer : ChunkSectionLayer.values()) {
			MeshData our = ours.renderedLayers.get(layer), their = theirs.renderedLayers.get(layer);
			if (our == null || their == null) {
				if (our != their) {
					return layer + (our == null ? " is missing" : " shouldn't be there");
				}
				continue;
			}
			String place = differentFace(our, their, section, region);
			if (place != null) {
				return layer + ": " + place;
			}
			if (!our.drawState().equals(their.drawState())) {
				return layer + ": " + our.drawState() + " instead of " + their.drawState();
			}
			ByteBuffer ourOrder = our.indexBuffer(), theirOrder = their.indexBuffer();
			if (!Objects.equals(ourOrder, theirOrder)) {
				return layer + ": the faces are sorted in another way";
			}
		}
		if ((ours.transparencyState == null) != (theirs.transparencyState == null)) {
			return "the centers for sorting are missing or shouldn't be there";
		}
		if (ours.transparencyState != null && theirs.transparencyState != null) {
			CompactVectorArray our = ours.transparencyState.centroids(), their = theirs.transparencyState.centroids();
			for (int face = 0; face < their.size(); face++) {
				if (our.getX(face) != their.getX(face) || our.getY(face) != their.getY(face) || our.getZ(face) != their.getZ(face)) {
					return "the center of face " + face + " is somewhere else";
				}
			}
		}
		return null;
	}

	/** Looks for the first face that isn't the same. */
	private static @Nullable String differentFace(MeshData our, MeshData their, SectionPos section, RenderSectionRegion region) {
		ByteBuffer ours = our.vertexBuffer(), theirs = their.vertexBuffer();
		int ourFaces = our.drawState().vertexCount() / 4, faces = their.drawState().vertexCount() / 4;
		long first = MemoryUtil.memAddress(ours), second = MemoryUtil.memAddress(theirs);
		for (int face = 0; face < Math.min(faces, ourFaces); face++) {
			long one = first + (long) face * Layer.FACE_BYTES, other = second + (long) face * Layer.FACE_BYTES;
			if (!sameFace(one, other, first + (long) ourFaces * Layer.FACE_BYTES, second + (long) faces * Layer.FACE_BYTES)) {
				return "face " + face + " of " + faces + " is " + tell(one, first + (long) ourFaces * Layer.FACE_BYTES, section, region)
						+ " instead of " + tell(other, second + (long) faces * Layer.FACE_BYTES, section, region);
			}
		}
		if (ourFaces != faces) {
			boolean more = ourFaces > faces;
			long next = (more ? first : second) + (long) Math.min(faces, ourFaces) * Layer.FACE_BYTES;
			return ourFaces + " faces instead of " + faces + ". The first that " + (more ? "shouldn't be there" : "is missing") + " is "
					+ tell(next, more ? first + (long) ourFaces * Layer.FACE_BYTES : second + (long) faces * Layer.FACE_BYTES, section, region);
		}
		if (ours.remaining() != theirs.remaining()) {
			return ours.remaining() + " bytes instead of " + theirs.remaining();
		}
		return null;
	}

	//? if >=26.4
	private static boolean sameFace(long one, long other, long ourShapes, long theirShapes) {
		return MemoryUtil.memGetInt(one) == MemoryUtil.memGetInt(other)
				&& MemoryUtil.memGetInt(one + 5) == MemoryUtil.memGetInt(other + 5)
				&& MemoryUtil.memGetInt(one + 9) == MemoryUtil.memGetInt(other + 9)
				&& MemoryUtil.memGetByte(one + 8) == MemoryUtil.memGetByte(other + 8)
				&& MemoryUtil.memGetLong(one + 12) == MemoryUtil.memGetLong(other + 12)
				&& MemoryUtil.memGetInt(one + 20) == MemoryUtil.memGetInt(other + 20)
				&& (!OtherMods.FABRIC_LIGHT || MemoryUtil.memGetByte(one + 4) == MemoryUtil.memGetByte(other + 4))
				&& sameShape(ourShapes, theirShapes, MemoryUtil.memGetInt(other + 20));
	}

	private static boolean sameShape(long ours, long theirs, int shape) {
		for (int corner = 0; corner < 4; corner++) {
			long offset = (long) shape * Layer.SHAPE_BYTES + (long) corner * ROW;
			boolean same = MemoryUtil.memGetLong(ours + offset) == MemoryUtil.memGetLong(theirs + offset)
					&& MemoryUtil.memGetInt(ours + offset + 8) == MemoryUtil.memGetInt(theirs + offset + 8)
					&& MemoryUtil.memGetLong(ours + offset + 12) == MemoryUtil.memGetLong(theirs + offset + 12)
					&& (!OtherMods.FABRIC_LIGHT || MemoryUtil.memGetInt(ours + offset + 20) == MemoryUtil.memGetInt(theirs + offset + 20));
			if (!same) {
				return false;
			}
		}
		return true;
	}

	private static String tell(long face, long shapes, SectionPos section, RenderSectionRegion region) {
		int place = MemoryUtil.memGetInt(face), shape = MemoryUtil.memGetInt(face + 20);
		float x = ((place & 0xFF) - 7) / 15.0F, y = ((place >> 8 & 0xFF) - 7) / 15.0F, z = ((place >> 16 & 0xFF) - 7) / 15.0F;
		BlockPos block = section.origin().offset(Math.round(x), Math.round(y), Math.round(z));
		StringBuilder text = new StringBuilder("[%s at %d %d %d, moved to %.2f %.2f %.2f, colour %08x, shade %08x, light %016x, shape %d:".formatted(
				region.getBlockState(block), block.getX(), block.getY(), block.getZ(), x, y, z, MemoryUtil.memGetInt(face + 5),
				MemoryUtil.memGetInt(face + 8), MemoryUtil.memGetLong(face + 12), shape));
		for (int corner = 0; corner < 4; corner++) {
			long address = shapes + (long) shape * Layer.SHAPE_BYTES + (long) corner * ROW;
			text.append(" (");
			for (int number = 0; number < 5; number++) {
				text.append(number == 0 ? "" : " ").append(MemoryUtil.memGetFloat(address + 4L * number));
			}
			text.append(')');
		}
		return text.append(']').toString();
	}
	//? else
	//- /** Nobody writes the last byte of a corner that says where its face looks. */
	//- private static boolean sameFace(long one, long other, long ourShapes, long theirShapes) {
	//- 	for (int number = 0; number < 4 * Layer.CORNER; number++) {
	//- 		int difference = MemoryUtil.memGetInt(one + 4L * number) ^ MemoryUtil.memGetInt(other + 4L * number);
	//- 		if ((number % Layer.CORNER == 7 ? difference & 0xFFFFFF : difference) != 0) {
	//- 			return false;
	//- 		}
	//- 	}
	//- 	return true;
	//- }
	//-
	//- private static String tell(long face, long shapes, SectionPos section, RenderSectionRegion region) {
	//- 	StringBuilder text = new StringBuilder("[");
	//- 	float[] middle = new float[3];
	//- 	for (int corner = 0; corner < 4; corner++) {
	//- 		long address = face + (long) corner * Layer.CORNER * Integer.BYTES;
	//- 		for (int axis = 0; axis < 3; axis++) {
	//- 			middle[axis] += MemoryUtil.memGetFloat(address + 4L * axis) / 4;
	//- 		}
	//- 		text.append("(%s %s %s, colour %08x, picture %s %s, light %08x%s) ".formatted(MemoryUtil.memGetFloat(address),
	//- 				MemoryUtil.memGetFloat(address + 4), MemoryUtil.memGetFloat(address + 8), MemoryUtil.memGetInt(address + 12),
	//- 				MemoryUtil.memGetFloat(address + 16), MemoryUtil.memGetFloat(address + 20), MemoryUtil.memGetInt(address + 24),
	//- 				Layer.CORNER == 8 ? ", direction %08x".formatted(MemoryUtil.memGetInt(address + 28)) : ""));
	//- 	}
	//- 	BlockPos block = section.origin().offset((int) Math.floor(middle[0]), (int) Math.floor(middle[1]), (int) Math.floor(middle[2]));
	//- 	return text.append("near %s at %s]".formatted(region.getBlockState(block), block.toShortString())).toString();
	//- }
	//? end
}
