package io.github.dpotentt.potentclient.gametest;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;

/** With -Dpotent.mixins, loads every class of the game that we change, says what doesn't fit, and ends the game before it begins. */
public final class MixinCheck implements PreLaunchEntrypoint {
	private static final String[] CONFIGS = {"potent-client.mixins.json", "potent-client.world.mixins.json", "potent-client-gametest.mixins.json"};

	@Override
	public void onPreLaunch() {
		if (System.getProperty("potent.mixins") == null) {
			return;
		}
		ClassLoader loader = MixinCheck.class.getClassLoader();
		int problems = 0;
		Set<String> targets = new TreeSet<>();
		try {
			for (String config : CONFIGS) {
				try (InputStream file = loader.getResourceAsStream(config)) {
					var json = JsonParser.parseReader(new InputStreamReader(file, StandardCharsets.UTF_8)).getAsJsonObject();
					for (var name : json.getAsJsonArray("client")) {
						targets.addAll(targets(loader, json.get("package").getAsString() + "." + name.getAsString()));
					}
				}
			}
		} catch (IOException e) {
			throw new AssertionError(e);
		}
		for (String target : targets) {
			try {
				Class.forName(target, false, loader);
			} catch (Throwable e) {
				problems++;
				Throwable cause = e;
				while (cause.getCause() != null) {
					cause = cause.getCause();
				}
				System.out.println("MIXIN " + target + ": " + cause);
			}
		}
		System.out.println("MIXINS: " + targets.size() + " classes, " + problems + " problems");
		System.out.flush();
		Runtime.getRuntime().halt(problems == 0 ? 0 : 1);
	}

	@SuppressWarnings("unchecked")
	private static Set<String> targets(ClassLoader loader, String mixin) throws IOException {
		ClassNode node = new ClassNode();
		try (InputStream file = loader.getResourceAsStream(mixin.replace('.', '/') + ".class")) {
			new ClassReader(file).accept(node, ClassReader.SKIP_CODE);
		}
		Set<String> found = new TreeSet<>();
		for (AnnotationNode annotation : node.invisibleAnnotations) {
			if (annotation.desc.equals("Lorg/spongepowered/asm/mixin/Mixin;")) {
				for (int i = 0; i < annotation.values.size(); i += 2) {
					for (Object value : (List<Object>) annotation.values.get(i + 1)) {
						found.add(value instanceof Type type ? type.getClassName() : value.toString().replace('/', '.'));
					}
				}
			}
		}
		return found;
	}
}
