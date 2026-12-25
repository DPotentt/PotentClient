package io.github.dpotentt.potentclient.terrain;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

/** Reads in the file of a mixin what it changes. Mods have to write that there, otherwise nobody could apply it. */
final class MixinFile {
	private static final String SHADOW = "Lorg/spongepowered/asm/mixin/Shadow;";

	private MixinFile() {
	}

	/** Whether a mixin changes one of these methods, or, if that is hard to tell, could change them. */
	static boolean changes(String mixin, Set<String> methods) {
		try (InputStream file = MixinFile.class.getClassLoader().getResourceAsStream(mixin.replace('.', '/') + ".class")) {
			if (file == null) {
				return true;
			}
			ClassNode code = new ClassNode();
			new ClassReader(file).accept(code, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
			return code.methods.stream().anyMatch(method -> changes(method, methods));
		} catch (IOException | RuntimeException e) {
			return true;
		}
	}

	private static boolean changes(MethodNode method, Set<String> methods) {
		List<AnnotationNode> notes = Stream.of(method.visibleAnnotations, method.invisibleAnnotations).filter(Objects::nonNull).flatMap(List::stream).toList();
		if (notes.stream().flatMap(note -> targets(note).stream()).anyMatch(target -> means(target.toString(), methods))) {
			return true;
		}
		// Without any of that, it replaces the method with the same name.
		return methods.contains(method.name) && notes.stream().noneMatch(note -> note.desc.equals(SHADOW));
	}

	/** What an annotation says about where it wants to go. */
	private static List<?> targets(AnnotationNode note) {
		for (int i = 0; note.values != null && i < note.values.size(); i += 2) {
			if (note.values.get(i).equals("method")) {
				return note.values.get(i + 1) instanceof List<?> several ? several : List.of(note.values.get(i + 1));
			}
		}
		return List.of();
	}

	/** Usually it's a name, with or without the types. Everything else can mean many methods. */
	private static boolean means(String target, Set<String> methods) {
		int types = target.indexOf('(');
		String name = target.substring(target.lastIndexOf(';', types < 0 ? target.length() : types) + 1, types < 0 ? target.length() : types);
		//? if <=1.21.11
		//- if (RuntimeNames.isUnclear(name)) {
		//- 	return true;
		//- }
		//? end
		return methods.contains(name) || !name.matches("[\\w$<>]+");
	}

	/** The first of them that changes one of the methods. */
	static @Nullable String find(Iterable<String> mixins, Set<String> methods) {
		for (String mixin : mixins) {
			if (changes(mixin, methods)) {
				return mixin;
			}
		}
		return null;
	}
}
