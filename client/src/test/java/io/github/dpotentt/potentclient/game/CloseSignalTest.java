package io.github.dpotentt.potentclient.game;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;

class CloseSignalTest {
	@Test
	@DisabledOnOs(OS.WINDOWS)
	void closesTheGameOnlyOnce() throws Exception {
		Semaphore first = new Semaphore(0);
		Semaphore second = new Semaphore(0);
		// The second listener comes before the first one. A signal that it has already had goes to the one behind it.
		CloseSignal.listen(first::release);
		CloseSignal.listen(second::release);

		raise();
		assertTrue(second.tryAcquire(10, TimeUnit.SECONDS));
		assertEquals(0, first.availablePermits());

		raise();
		assertTrue(first.tryAcquire(10, TimeUnit.SECONDS));
		assertEquals(0, second.availablePermits());
	}

	private static void raise() throws Exception {
		Class<?> type = Class.forName("sun.misc.Signal");
		type.getMethod("raise", type).invoke(null, type.getConstructor(String.class).newInstance("TERM"));
	}
}
