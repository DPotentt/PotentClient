package io.github.dpotentt.potentclient.gametest;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Parts of the game that only the tests need. */
public final class Hidden {
	private Hidden() {
	}

	public static Object get(Class<?> kind, Object from, String name) {
		try {
			return field(kind, name).get(from);
		} catch (ReflectiveOperationException e) {
			throw new AssertionError(e);
		}
	}

	public static void set(Class<?> kind, Object of, String name, Object value) {
		try {
			field(kind, name).set(of, value);
		} catch (ReflectiveOperationException e) {
			throw new AssertionError(e);
		}
	}

	public static Object call(Class<?> kind, Object of, String name, Class<?> parameter, Object value) {
		try {
			Method method = kind.getDeclaredMethod(name, parameter);
			method.setAccessible(true);
			return method.invoke(of, value);
		} catch (ReflectiveOperationException e) {
			throw new AssertionError(e);
		}
	}

	static Field field(Class<?> kind, String name) throws ReflectiveOperationException {
		Field field = kind.getDeclaredField(name);
		field.setAccessible(true);
		return field;
	}
}
