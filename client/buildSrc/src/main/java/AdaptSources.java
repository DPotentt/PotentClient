import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.inject.Inject;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.FileSystemOperations;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.CacheableTask;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputDirectory;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;

/**
 * Makes the source for one Minecraft version out of the one that is written for the newest version. How is explained in
 * client/README.md. The numbers of the lines stay the same, so messages of the compiler and of a crashed game lead to the right place.
 */
@CacheableTask
public abstract class AdaptSources extends DefaultTask {
	private static final Pattern MARK = Pattern.compile("^\\s*(//|#)\\? (if|elif|else|end|file)\\b\\s*(.*?)\\s*$");
	private static final Pattern OLD_LINE = Pattern.compile("^(\\s*)(//|#)- ?");

	@Input
	public abstract Property<String> getMinecraft();

	/** The version that the common source is written for. */
	@Input
	public abstract Property<String> getNewest();

	/** Which part of the mod, such as {@code main/java}. */
	@Input
	public abstract Property<String> getPart();

	@InputDirectory
	@PathSensitive(PathSensitivity.RELATIVE)
	public abstract DirectoryProperty getSources();

	@InputFile
	@PathSensitive(PathSensitivity.NONE)
	public abstract RegularFileProperty getRenames();

	@OutputDirectory
	public abstract DirectoryProperty getOutput();

	@Inject
	protected abstract FileSystemOperations getFiles();

	private record Rename(int[] until, Pattern from, String to) {
	}

	@TaskAction
	public void adapt() throws IOException {
		int[] wanted = version(this.getMinecraft().get());
		int[] newest = version(this.getNewest().get());
		Path src = this.getSources().get().getAsFile().toPath();
		List<Rename> renames = readRenames(this.getRenames().get().getAsFile().toPath());
		// The common files, and files of their own for an older version. Those hold for all versions before it as well, until there is an older one.
		Map<String, Path> files = new TreeMap<>();
		Map<String, int[]> writtenFor = new TreeMap<>();
		collect(src.resolve(this.getPart().get()), newest, files, writtenFor);
		File[] older = src.resolve("older").toFile().listFiles(File::isDirectory);
		if (older != null) {
			Stream.of(older).sorted((a, b) -> compare(version(b.getName()), version(a.getName())))
					.filter(folder -> compare(version(folder.getName()), wanted) >= 0).forEach(folder ->
							collect(folder.toPath().resolve(this.getPart().get()), version(folder.getName()), files, writtenFor));
		}
		Path output = this.getOutput().get().getAsFile().toPath();
		this.getFiles().delete(what -> what.delete(output));
		for (Map.Entry<String, Path> file : files.entrySet()) {
			byte[] bytes = Files.readAllBytes(file.getValue());
			Path target = output.resolve(file.getKey());
			if (file.getKey().matches(".*\\.(java|json|classtweaker)")) {
				String text = adapt(new String(bytes, java.nio.charset.StandardCharsets.UTF_8), wanted, writtenFor.get(file.getKey()), renames, file.getValue());
				if (text == null) {
					continue;
				}
				bytes = text.getBytes(java.nio.charset.StandardCharsets.UTF_8);
			}
			Files.createDirectories(target.getParent());
			Files.write(target, bytes);
		}
	}

	/** For the one file that is already needed while Gradle sets up the project. @return it, as it is for this version */
	public static File now(File source, File renames, String minecraft, String newest, File target) throws IOException {
		String text = adapt(Files.readString(source.toPath()), version(minecraft), version(newest), readRenames(renames.toPath()), source.toPath());
		if (!target.isFile() || !Files.readString(target.toPath()).equals(text)) {
			Files.createDirectories(target.toPath().getParent());
			Files.writeString(target.toPath(), text);
		}
		return target;
	}

	private static void collect(Path folder, int[] version, Map<String, Path> files, Map<String, int[]> writtenFor) {
		if (!Files.isDirectory(folder)) {
			return;
		}
		try (Stream<Path> all = Files.walk(folder)) {
			all.filter(Files::isRegularFile).forEach(file -> {
				String name = folder.relativize(file).toString().replace(File.separatorChar, '/');
				files.put(name, file);
				writtenFor.put(name, version);
			});
		} catch (IOException e) {
			throw new GradleException("Can't read " + folder, e);
		}
	}

	/** @return {@code null} if this version doesn't have the file */
	private static String adapt(String text, int[] wanted, int[] writtenFor, List<Rename> renames, Path file) {
		String[] lines = text.split("\n", -1);
		boolean marks = text.contains("//? ") || text.contains("#? ");
		boolean java = file.toString().endsWith(".java");
		// null outside of a block, otherwise whether these lines are wanted, and whether some have been already
		Boolean here = null;
		boolean done = false;
		for (int i = 0; marks && i < lines.length; i++) {
			var mark = MARK.matcher(lines[i]);
			if (mark.matches()) {
				String where = file + ":" + (i + 1);
				String condition = mark.group(3);
				switch (mark.group(2)) {
					case "file" -> {
						if (!holds(condition, wanted, where)) {
							return null;
						}
					}
					case "if" -> {
						if (here != null) {
							throw new GradleException(where + ": a block inside of another one");
						}
						here = holds(condition, wanted, where);
						done = here;
					}
					case "elif", "else" -> {
						if (here == null) {
							throw new GradleException(where + ": there is no block here");
						}
						here = !done && (condition.isEmpty() || holds(condition, wanted, where));
						done |= here;
					}
					default -> {
						if (here == null) {
							throw new GradleException(where + ": there is no block here");
						}
						here = null;
					}
				}
				lines[i] = "";
			} else if (here != null) {
				lines[i] = here ? OLD_LINE.matcher(lines[i]).replaceFirst("$1") : "";
			}
		}
		if (here != null) {
			throw new GradleException(file + ": a block without an end");
		}
		for (int i = 0; i < lines.length; i++) {
			if (!lines[i].isEmpty()) {
				for (Rename rename : renames) {
					if (compare(wanted, rename.until) <= 0 && compare(rename.until, writtenFor) < 0) {
						lines[i] = rename.from.matcher(lines[i]).replaceAll(rename.to);
					}
				}
			}
		}
		String result = String.join("\n", lines);
		return java ? result : result.replaceAll("\n{2,}", "\n").replaceAll(",(\\s*[\\]}])", "$1");
	}

	private static List<Rename> readRenames(Path file) throws IOException {
		List<Rename> renames = new ArrayList<>();
		int[] until = null;
		int number = 0;
		for (String line : Files.readAllLines(file)) {
			number++;
			if (line.isBlank() || line.startsWith("#")) {
				continue;
			}
			if (line.startsWith("<=")) {
				until = version(line.substring(2).trim());
				continue;
			}
			String[] parts = line.trim().split("\\s+=>\\s*", 2);
			if (parts.length != 2 || until == null) {
				throw new GradleException(file + ":" + number + ": this is not a rename");
			}
			renames.add(new Rename(until, Pattern.compile(parts[0]), parts[1]));
		}
		return renames;
	}

	/** @param condition such as {@code >=26.3}, or several with spaces between them that all have to hold */
	private static boolean holds(String condition, int[] version, String where) {
		boolean all = true;
		for (String part : condition.split("\\s+")) {
			var found = Pattern.compile("(>=|<=|>|<|=)([0-9.]+)").matcher(part);
			if (!found.matches()) {
				throw new GradleException(where + ": this is not a condition: " + condition);
			}
			int order = compare(version, version(found.group(2)));
			all &= switch (found.group(1)) {
				case ">=" -> order >= 0;
				case "<=" -> order <= 0;
				case ">" -> order > 0;
				case "<" -> order < 0;
				default -> order == 0;
			};
		}
		return all;
	}

	private static int[] version(String text) {
		return Arrays.stream(text.split("\\.")).mapToInt(Integer::parseInt).toArray();
	}

	private static int compare(int[] a, int[] b) {
		for (int i = 0; i < Math.max(a.length, b.length); i++) {
			int order = Integer.compare(i < a.length ? a[i] : 0, i < b.length ? b[i] : 0);
			if (order != 0) {
				return order;
			}
		}
		return 0;
	}
}
