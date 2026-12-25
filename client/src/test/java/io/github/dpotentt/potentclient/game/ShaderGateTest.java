package io.github.dpotentt.potentclient.game;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(20)
class ShaderGateTest {
	private final ShaderGate gate = new ShaderGate();

	@Test
	void nothingBeginsOnceItIsClosed() {
		assertEquals("made", this.gate.pass(() -> "made", "nothing"));
		this.gate.close();
		assertEquals("nothing", this.gate.pass(() -> fail("the game is closing"), "nothing"));
	}

	@Test
	void severalPassAtTheSameTime() throws Exception {
		CountDownLatch both = new CountDownLatch(2);
		Runnable work = () -> assertTrue(this.gate.pass(() -> {
			both.countDown();
			try {
				return both.await(10, TimeUnit.SECONDS);
			} catch (InterruptedException e) {
				return false;
			}
		}, false));
		CompletableFuture.allOf(CompletableFuture.runAsync(work), CompletableFuture.runAsync(work)).get();
	}

	@Test
	void closingWaitsForWorkThatHasBegun() throws Exception {
		CountDownLatch begun = new CountDownLatch(1);
		CompletableFuture<Void> end = new CompletableFuture<>();
		CompletableFuture<String> work = CompletableFuture.supplyAsync(() -> this.gate.pass(() -> {
			begun.countDown();
			end.join();
			return "made";
		}, "nothing"));
		begun.await();
		CompletableFuture<Void> closing = CompletableFuture.runAsync(this.gate::close);
		try {
			closing.get(200, TimeUnit.MILLISECONDS);
			fail("it didn't wait");
		} catch (TimeoutException e) {
			assertFalse(work.isDone());
		}
		end.complete(null);
		assertEquals("made", work.get());
		closing.get();
	}

	@Test
	void aFailureLeavesTheGateFree() {
		try {
			this.gate.pass(() -> {
				throw new IllegalStateException("a broken shader");
			}, null);
			fail("it has to be passed on");
		} catch (IllegalStateException e) {
			this.gate.close();
		}
	}
}
