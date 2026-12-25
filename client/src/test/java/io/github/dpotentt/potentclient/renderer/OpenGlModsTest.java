//? file <=26.1.2
package io.github.dpotentt.potentclient.renderer;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import org.junit.jupiter.api.Test;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GLCapabilities;

class OpenGlModsTest {
	private static final class Caller {
		static String version() {
			return GL11C.glGetString(GL11C.GL_VERSION);
		}
	}

	/** Names things of OpenGL, but calls none of its functions. */
	private static final class Bystander {
		static boolean isNew(GLCapabilities card) {
			return card.OpenGL45 && !"org/lwjgl/opengl/GL11.glGetString".isEmpty();
		}
	}

	private static byte[] read(Class<?> type) throws IOException {
		try (InputStream file = type.getResourceAsStream(type.getName().substring(type.getPackageName().length() + 1) + ".class")) {
			return file.readAllBytes();
		}
	}

	@Test
	void findsCallsAndNothingElse() throws IOException {
		assertTrue(OpenGlMods.callsOpenGl(read(Caller.class)));
		assertFalse(OpenGlMods.callsOpenGl(read(Bystander.class)));
		assertFalse(OpenGlMods.callsOpenGl(read(OpenGlModsTest.class)));
	}
}
