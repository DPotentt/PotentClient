package io.github.dpotentt.potentclient.game;

import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.Supplier;

/**
 * The game gets its shaders ready on several threads in the background. When it closes, it lets go of the graphics driver first and stops these
 * threads afterwards. A thread that is still at work in the driver then crashes Java, which happens if the game is closed while it loads.
 * With this gate, closing waits for the shaders that have been begun, and no others are begun.
 */
public final class ShaderGate {
	/** Many threads may pass at the same time, and closing needs all of them to be through. */
	private final ReadWriteLock gate = new ReentrantReadWriteLock();
	private boolean closed;

	/** Does the work, or answers with this if the gate is closed. */
	public <T> T pass(Supplier<T> work, T whenClosed) {
		Lock lock = this.gate.readLock();
		lock.lock();
		try {
			return this.closed ? whenClosed : work.get();
		} finally {
			lock.unlock();
		}
	}

	/** Returns as soon as nobody is at work any more. */
	public void close() {
		Lock lock = this.gate.writeLock();
		lock.lock();
		this.closed = true;
		lock.unlock();
	}
}
