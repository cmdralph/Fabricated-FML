package io.github.cmdralph.fabricatedfml.tools.names;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;

import io.github.cmdralph.fabricatedfml.tools.Main;

/**
 * A small game of one version in the files the program reads: the obfuscated jar, the three files of names in their own
 * formats and, to prove the table against, the jar as Fabric renames it. Members are written {@code name} and a descriptor.
 */
final class Versions {
	static final int PUBLIC = Opcodes.ACC_PUBLIC;
	static final int ABSTRACT = Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT;

	/** A class of one of the jars. */
	static final class Type {
		private final int access;
		private final String name;
		private final String superName;
		private final String[] interfaces;
		private final List<Object[]> members = new ArrayList<>();

		private Type(int access, String name, String superName, String... interfaces) {
			this.access = access;
			this.name = name;
			this.superName = superName;
			this.interfaces = interfaces;
		}

		/** @param descriptor a method's if it starts with a parenthesis, else a field's */
		Type member(int flags, String member, String descriptor) {
			members.add(new Object[] {flags, member, descriptor});
			return this;
		}

		private byte[] bytes() {
			ClassWriter writer = new ClassWriter(0);
			writer.visit(Opcodes.V17, access, name, null, superName, interfaces);
			for (Object[] each : members) {
				String descriptor = (String) each[2];
				if (descriptor.startsWith("(")) writer.visitMethod((int) each[0], (String) each[1], descriptor, null, null).visitEnd();
				else writer.visitField((int) each[0], (String) each[1], descriptor, null, null).visitEnd();
			}
			writer.visitEnd();
			return writer.toByteArray();
		}
	}

	static Type type(String name, String superName, String... interfaces) {
		return new Type(PUBLIC, name, superName, interfaces);
	}

	static Type contract(String name, String... interfaces) {
		return new Type(Opcodes.ACC_PUBLIC | Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT, name, "java/lang/Object", interfaces);
	}

	final Map<String, Type> obfuscated = new LinkedHashMap<>();
	final Map<String, Type> renamed = new LinkedHashMap<>();
	/** The obfuscated classes that the server's jar lacks. */
	final Set<String> clientOnly = new HashSet<>();
	/** The classes that the platform's patched jar holds, by Mojang's names; without any, the program isn't given the jar. */
	final Set<String> patched = new LinkedHashSet<>();
	/** Obfuscated classes that only the server's jar has. */
	final Map<String, Type> serverOnly = new LinkedHashMap<>();
	final StringBuilder mojang = new StringBuilder("# a comment\n");
	final StringBuilder tsrg = new StringBuilder("tsrg2 obf srg id\n");
	final StringBuilder tiny = new StringBuilder("v1\tofficial\tintermediary\n");

	private final Path dir;

	Versions(Path dir) {
		this.dir = dir;
	}

	Versions obfuscated(Type... types) {
		for (Type type : types) obfuscated.put(type.name, type);
		return this;
	}

	Versions renamed(Type... types) {
		for (Type type : types) renamed.put(type.name, type);
		return this;
	}

	Path out() {
		return dir.resolve("out/names.txt");
	}

	private static Path jar(Path file, Map<String, byte[]> entries) throws IOException {
		try (OutputStream out = Files.newOutputStream(file); ZipOutputStream zip = new ZipOutputStream(out)) {
			for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
				zip.putNextEntry(new ZipEntry(entry.getKey()));
				zip.write(entry.getValue());
				zip.closeEntry();
			}
		}
		return file;
	}

	private static Map<String, byte[]> classes(Map<String, Type> types) {
		Map<String, byte[]> entries = new LinkedHashMap<>();
		types.values().forEach(type -> entries.put(type.name + ".class", type.bytes()));
		return entries;
	}

	Path renamedJar(String file, Map<String, Type> types) throws IOException {
		return jar(dir.resolve(file), classes(types));
	}

	/** Runs the program on these files. @param jars the renamed jars to prove the table against */
	String make(Path... jars) throws Exception {
		Path mojangFile = Files.writeString(dir.resolve("client.txt"), mojang);
		Path tsrgFile = Files.writeString(dir.resolve("joined.tsrg"), tsrg);
		Path intermediary = jar(dir.resolve("intermediary.jar"), Map.of("mappings/mappings.tiny", tiny.toString().getBytes(StandardCharsets.UTF_8)));
		Path game = jar(dir.resolve("client.jar"), classes(obfuscated));
		Map<String, Type> onServer = new LinkedHashMap<>(obfuscated);
		onServer.keySet().removeAll(clientOnly);
		onServer.putAll(serverOnly);
		Path server = jar(dir.resolve("server.jar"), classes(onServer));
		List<String> arguments = new ArrayList<>(List.of("names", "--mojang", mojangFile.toString(), "--tsrg", tsrgFile.toString(),
				"--intermediary", intermediary.toString(), "--obf", game.toString(), "--server", server.toString(), "--out", out().toString()));
		if (!patched.isEmpty()) {
			Map<String, Type> added = new LinkedHashMap<>();
			patched.forEach(name -> added.put(name, type(name, "java/lang/Object")));
			arguments.add("--patched");
			arguments.add(jar(dir.resolve("patched.jar"), classes(added)).toString());
		}
		if (jars.length > 0) {
			arguments.add("--renamed");
			arguments.add(String.join(",", Arrays.stream(jars).map(Path::toString).toList()));
		}
		Main.main(arguments.toArray(String[]::new));
		return Files.readString(out());
	}
}
