package io.github.dpotentt.potentclient;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class CoresTest {
	private static int[] parsed(String list) {
		return Cores.parse(list).stream().toArray();
	}

	private static void isSame(int[] expected, String list) {
		assertEquals(IntStream.of(expected).boxed().toList(), IntStream.of(parsed(list)).boxed().toList());
	}

	@Test
	void listsOfProcessorsAreRead() {
		isSame(new int[] {0, 1, 2, 3}, "0-3\n");
		isSame(new int[] {0, 2, 8, 9, 10, 70}, "0,2,8-10,70");
		isSame(new int[] {5}, "5");
		isSame(new int[0], "\n");
	}

	@Test
	void thereHaveToBeEnoughSlowCores() {
		assertTrue(Cores.isWorthIt(2, 8));
		assertTrue(Cores.isWorthIt(8, 16));
		assertFalse(Cores.isWorthIt(6, 8));
		assertFalse(Cores.isWorthIt(6, 4));
		assertFalse(Cores.isWorthIt(0, 8));
		assertFalse(Cores.isWorthIt(4, 0));
	}

	@Test
	void onlyWorkInTheBackgroundIsMoved() {
		assertTrue(Cores.isBackground("Worker-Main-12"));
		assertTrue(Cores.isBackground("C2 CompilerThre"));
		assertFalse(Cores.isBackground("Render thread"));
		assertFalse(Cores.isBackground("Server thread"));
		assertFalse(Cores.isBackground("java"));
	}
}
