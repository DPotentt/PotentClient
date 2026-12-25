package io.github.dpotentt.potentclient.video;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

class Mpeg1Test {
	private static final Path VIDEO = Path.of("../shared/media/title-screen.m1v");
	private static final int[][] PLACES = {{100, 100}, {960, 540}, {1800, 960}, {480, 840}, {1440, 240}, {959, 539}};
	/** The number of a picture, and the colours that ffmpeg finds in these places. */
	private static final int[][] FFMPEG = {
			{0, 0x120A06, 0x5E4637, 0x2C4C18, 0x0B0306, 0x17220A, 0x654938},
			{1, 0x120A06, 0x5E4637, 0x2E4D19, 0x0B0307, 0x17220A, 0x664A39},
			{89, 0x0D0C06, 0x63493A, 0x32501D, 0x0E0709, 0x1A2309, 0x664A39},
			{90, 0x100A06, 0x62493A, 0x33511F, 0x0B0505, 0x1B240B, 0x654B39},
			{300, 0x0D0D02, 0x624935, 0x284218, 0x0B0507, 0x283314, 0x654B36},
			{575, 0x120A04, 0x604835, 0x2E4F19, 0x0D0608, 0x1C250F, 0x624735}
	};

	@Test
	void allPicturesAreAsFfmpegReadsThem() throws IOException {
		Mpeg1 video = new Mpeg1(Files.readAllBytes(VIDEO));
		assertEquals(1920, video.width());
		assertEquals(1080, video.height());
		assertEquals(30, video.perSecond());
		int[] line = new int[video.width()];
		int next = 0;
		for (int i = 0; i < 576; i++) {
			assertFalse(video.next(), "picture " + i + " isn't the first again");
			if (FFMPEG[next][0] == i) {
				compare(video, FFMPEG[next], line);
				next = Math.min(next + 1, FFMPEG.length - 1);
			}
		}
		assertTrue(video.next(), "then it begins again");
		compare(video, FFMPEG[0], line);
	}

	private static void compare(Mpeg1 video, int[] expected, int[] line) {
		for (int i = 0; i < PLACES.length; i++) {
			video.readLine(PLACES[i][1], line);
			int color = line[PLACES[i][0]];
			int wanted = expected[i + 1];
			assertEquals(0xFF, color >>> 24);
			// The lowest byte is red. Everybody rounds a little differently.
			assertEquals(wanted >> 16 & 0xFF, color & 0xFF, 8, "red in picture " + expected[0] + ", place " + i);
			assertEquals(wanted >> 8 & 0xFF, color >> 8 & 0xFF, 8, "green in picture " + expected[0] + ", place " + i);
			assertEquals(wanted & 0xFF, color >> 16 & 0xFF, 8, "blue in picture " + expected[0] + ", place " + i);
		}
	}

	@Test
	void aDamagedFileIsNoticed() throws IOException {
		assertThrows(IllegalStateException.class, () -> new Mpeg1(new byte[0]));
		assertThrows(IllegalStateException.class, () -> new Mpeg1("not a video at all".getBytes()));
		byte[] half = Arrays.copyOf(Files.readAllBytes(VIDEO), 40_000);
		assertThrows(IllegalStateException.class, () -> new Mpeg1(half).next());
	}
}
