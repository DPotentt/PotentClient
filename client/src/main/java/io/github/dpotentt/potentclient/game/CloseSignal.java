package io.github.dpotentt.potentclient.game;

import java.lang.reflect.Proxy;

/**
 * The launcher's "stop" and a computer that shuts down ask a program to end with a signal. Java obeys by ending at once,
 * and the window is never closed properly, which can even crash GNOME's desktop (mutter 46). So this closes the game
 * as the button of its window does.
 */
public final class CloseSignal {
	/** Windows doesn't have it. There, the launcher closes the window itself. */
	private static final String NAME = "TERM";
	/** Part of Java, but the compiler warns about it, because other makers of Java may leave it out. */
	private static final String SIGNAL = "sun.misc.Signal", HANDLER = "sun.misc.SignalHandler";

	private CloseSignal() {
	}

	/**
	 * Calls this for the first signal. Another one has Java's usual effect again, in case that the game hangs.
	 *
	 * @throws ReflectiveOperationException if this Java can't do it
	 */
	public static void listen(Runnable close) throws ReflectiveOperationException {
		Class<?> type = Class.forName(SIGNAL);
		Class<?> handlerType = Class.forName(HANDLER);
		Object signal = type.getConstructor(String.class).newInstance(NAME);
		var handle = type.getMethod("handle", type, handlerType);
		Object[] usual = new Object[1];
		Object handler = Proxy.newProxyInstance(handlerType.getClassLoader(), new Class<?>[]{handlerType}, (self, method, arguments) -> {
			if (!method.getName().equals("handle")) {
				return switch (method.getName()) {
					case "equals" -> self == arguments[0];
					case "hashCode" -> System.identityHashCode(self);
					default -> CloseSignal.class.getSimpleName();
				};
			}
			handle.invoke(null, signal, usual[0]);
			close.run();
			return null;
		});
		usual[0] = handle.invoke(null, signal, handler);
	}
}
