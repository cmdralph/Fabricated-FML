package io.github.cmdralph.fabricatedfml.tools;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;

/** Checks Forge's patches against the patched game that {@code games} has made of them. */
final class ForgeGame {
	/** A name that SRG gives a member, where it isn't part of a longer word. */
	private static final Pattern SRG = Pattern.compile("(?<![\\w$])[mf]_\\d+_(?![\\w$])");
	private static final String PATCH = ".java.patch";

	private ForgeGame() {
	}

	/**
	 * Fails on what would otherwise only leave something out: a patch of a class the game doesn't have, or a member it
	 * writes by an SRG name that neither the table nor the patched classes have.
	 *
	 * @param folder  the patches, by the class's name as Mojang gives it
	 * @param patched the patched game as prepared
	 */
	static void checkPatches(Path folder, Map<String, byte[]> patched, SrgNames names) throws IOException {
		List<Path> files;
		try (Stream<Path> all = Files.walk(folder)) {
			files = all.filter(file -> file.toString().endsWith(PATCH)).sorted().toList();
		}
		if (files.isEmpty()) throw new IOException("No patch files in " + folder);
		Set<String> lost = new TreeSet<>();
		for (Path file : files) {
			String relative = folder.relativize(file).toString().replace('\\', '/');
			String source = names.game(relative.substring(0, relative.length() - PATCH.length()));
			if (!patched.containsKey(source + ".class")) {
				lost.add(relative + ": the game has no class " + source);
				continue;
			}
			Set<String> unknown = new TreeSet<>();
			for (String line : Files.readString(file, StandardCharsets.UTF_8).split("\\R")) {
				if (!line.startsWith("+") || line.startsWith("+++")) continue;
				for (Matcher name = SRG.matcher(line); name.find();) {
					if (!names.knows(name.group())) unknown.add(name.group());
				}
			}
			// The platform may declare a member under an SRG name the table has no row for, which it then keeps.
			if (!unknown.isEmpty()) unknown.removeAll(members(patched, source));
			unknown.forEach(name -> lost.add(relative + ": no member " + name));
		}
		if (!lost.isEmpty()) throw new IOException("Patches name what can't be found: " + lost);
	}

	/** The names of the fields and methods of a source file's classes. */
	private static Set<String> members(Map<String, byte[]> files, String source) {
		Set<String> members = new HashSet<>();
		files.forEach((path, bytes) -> {
			if (!path.equals(source + ".class") && !(path.startsWith(source + "$") && path.endsWith(".class"))) return;
			ClassNode node = NestedClasses.node(bytes, ClassReader.SKIP_CODE);
			node.fields.forEach(field -> members.add(field.name));
			node.methods.forEach(method -> members.add(method.name));
		});
		return members;
	}
}
