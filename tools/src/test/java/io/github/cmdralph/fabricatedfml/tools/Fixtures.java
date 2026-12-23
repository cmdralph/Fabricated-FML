package io.github.cmdralph.fabricatedfml.tools;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import javax.tools.FileObject;
import javax.tools.ForwardingJavaFileManager;
import javax.tools.JavaFileManager;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;

/**
 * A small game before and after its patches, written once: a line starting with {@code +} is one the platform adds, one
 * starting with {@code -} is one it removes. Classes are compiled with the JDK's compiler, as both real builds are.
 */
public final class Fixtures {
	private final Map<String, String> sources = new LinkedHashMap<>();

	/** @param name a class's internal name */
	public Fixtures add(String name, String marked) {
		sources.put(name, marked);
		return this;
	}

	public Map<String, byte[]> vanilla() {
		return compile(side('-'), Map.of());
	}

	/** The patched game, and the platform's own classes under {@code net/neoforged/}. */
	public Map<String, byte[]> patched() {
		return compile(side('+'), Map.of());
	}

	/** Writes a patch file for each source that changes. */
	public Path patches(Path folder) throws IOException {
		for (Map.Entry<String, String> source : sources.entrySet()) {
			String patch = patch(source.getValue());
			if (patch == null || source.getKey().startsWith("net/neoforged/")) continue;
			Path file = folder.resolve(source.getKey() + ".java.patch");
			Files.createDirectories(file.getParent());
			Files.writeString(file, patch);
		}
		return folder;
	}

	/** The whole source as one hunk, or null when no line is marked. */
	static String patch(String marked) {
		StringBuilder patch = new StringBuilder("--- a/File.java\n+++ b/File.java\n@@ -1 +1 @@\n");
		boolean changed = false;
		for (String line : marked.split("\n")) {
			boolean mark = line.startsWith("+") || line.startsWith("-");
			changed |= mark;
			patch.append(mark ? line : " " + line).append('\n');
		}
		return changed ? patch.toString() : null;
	}

	private Map<String, String> side(char kept) {
		Map<String, String> side = new LinkedHashMap<>();
		sources.forEach((name, marked) -> {
			StringBuilder text = new StringBuilder();
			for (String line : marked.split("\n")) {
				if (line.startsWith("+") || line.startsWith("-")) {
					if (line.charAt(0) == kept) text.append(line, 1, line.length()).append('\n');
				} else {
					text.append(line).append('\n');
				}
			}
			if (!text.toString().isBlank()) side.put(name, text.toString());
		});
		return side;
	}

	/** Class files by path. */
	static Map<String, byte[]> compile(Map<String, String> sources, Map<String, byte[]> into) {
		List<JavaFileObject> units = new ArrayList<>();
		sources.forEach((name, text) -> units.add(new SimpleJavaFileObject(URI.create("string:///" + name + ".java"), JavaFileObject.Kind.SOURCE) {
			@Override
			public CharSequence getCharContent(boolean ignoreEncodingErrors) {
				return text;
			}
		}));
		Map<String, ByteArrayOutputStream> outputs = new TreeMap<>();
		var compiler = ToolProvider.getSystemJavaCompiler();
		var files = new ForwardingJavaFileManager<JavaFileManager>(compiler.getStandardFileManager(null, null, StandardCharsets.UTF_8)) {
			@Override
			public JavaFileObject getJavaFileForOutput(Location location, String name, JavaFileObject.Kind kind, FileObject sibling) {
				String path = name.replace('.', '/') + ".class";
				return new SimpleJavaFileObject(URI.create("string:///" + path), kind) {
					@Override
					public OutputStream openOutputStream() {
						return outputs.computeIfAbsent(path, ignored -> new ByteArrayOutputStream());
					}
				};
			}
		};
		if (!compiler.getTask(null, files, null, List.of("-proc:none", "-g"), null, units).call()) {
			throw new AssertionError("The fixture doesn't compile");
		}
		Map<String, byte[]> classes = new TreeMap<>(into);
		outputs.forEach((path, out) -> classes.put(path, out.toByteArray()));
		return classes;
	}

	/** The files of a platform jar that declares these access transformers and injected interfaces. */
	public static Map<String, byte[]> platformJar(Map<String, byte[]> classes, String accessTransformer, String interfaces) {
		Map<String, byte[]> files = new TreeMap<>();
		classes.forEach((path, bytes) -> {
			if (path.startsWith("net/neoforged/")) files.put(path, bytes);
		});
		text(files, "META-INF/neoforge.mods.toml", """
				license = "test"
				[[mods]]
				modId = "neoforge"
				[[accessTransformers]]
				file = "META-INF/accesstransformer.cfg"
				""");
		text(files, "META-INF/accesstransformer.cfg", accessTransformer);
		text(files, "META-INF/injected-interfaces.json", interfaces);
		return files;
	}

	private static void text(Map<String, byte[]> files, String path, String text) {
		files.put(path, text.getBytes(StandardCharsets.UTF_8));
	}
}
