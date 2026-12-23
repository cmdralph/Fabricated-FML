package io.github.cmdralph.fabricatedfml.tools.seams;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import javax.tools.FileObject;
import javax.tools.ForwardingJavaFileManager;
import javax.tools.JavaFileManager;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;

/** Compiles sources held in memory and writes jars. */
public final class Compiled {
	private Compiled() {
	}

	/**
	 * @param sources by internal name
	 * @param against classes the sources may use, by path
	 * @return the class files of the sources, by path
	 */
	public static Map<String, byte[]> compile(Map<String, String> sources, Map<String, byte[]> against) {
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
		try {
			Path classPath = Files.createTempFile("ffml-against", ".jar");
			try {
				jar(classPath, against);
				List<String> options = List.of("-proc:none", "-classpath", classPath.toString());
				if (!compiler.getTask(null, files, null, options, null, units).call()) throw new AssertionError("The fixture doesn't compile");
			} finally {
				Files.delete(classPath);
			}
		} catch (IOException e) {
			throw new AssertionError(e);
		}
		Map<String, byte[]> classes = new TreeMap<>();
		outputs.forEach((path, out) -> classes.put(path, out.toByteArray()));
		return classes;
	}

	public static Path jar(Path jar, Map<String, byte[]> files) throws IOException {
		try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(jar))) {
			for (Map.Entry<String, byte[]> file : new TreeMap<>(files).entrySet()) {
				out.putNextEntry(new ZipEntry(file.getKey()));
				out.write(file.getValue());
			}
		}
		return jar;
	}
}
