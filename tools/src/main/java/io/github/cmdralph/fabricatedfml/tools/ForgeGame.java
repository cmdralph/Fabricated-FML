package io.github.cmdralph.fabricatedfml.tools;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.ClassNode;

import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.json.JsonException;

/**
 * The patched game of Forge's as the generators take it. The table of names has no row for the classes that patches nest in
 * the game's, so those keep Mojang's name although the class around them has another: they get its name, as a nest is one
 * package. And Forge compiled its classes again, which names the lambdas anew, so each gets the name of the game's lambda
 * that the pairs of the inputs say it is.
 */
final class ForgeGame {
	/** A name that SRG gives a member, where it isn't part of a longer word. */
	private static final Pattern SRG = Pattern.compile("(?<![\\w$])[mf]_\\d+_(?![\\w$])");
	private static final String PATCH = ".java.patch";
	/** Behind the name of an added class that another has, as {@link NestedClasses#align} puts it. */
	private static final String ADDED = "_added";
	/** Behind the name of a lambda that no pair names, where one of the game's has it. */
	private static final String OWN = "$ffml";

	private ForgeGame() {
	}

	/**
	 * @param vanilla the game's files
	 * @param patched the patched game's
	 * @param lambdas what {@code games} writes: by patched class, which of its lambdas is which of the plain one's
	 */
	static Map<String, byte[]> prepare(Map<String, byte[]> vanilla, Map<String, byte[]> patched, SrgNames names, String lambdas)
			throws IOException {
		Map<String, String> renames = new TreeMap<>();
		Set<String> used = new HashSet<>();
		for (String path : patched.keySet()) {
			if (!path.endsWith(".class") || vanilla.containsKey(path)) continue;
			String name = path.substring(0, path.length() - 6);
			String game = names.game(name);
			if (game.equals(name)) continue;
			// A number Mojang's compiler gave may be another class's among Intermediary's.
			while (vanilla.containsKey(game + ".class") || patched.containsKey(game + ".class") || !used.add(game)) game += ADDED;
			renames.put(name, game);
		}
		lambdas(vanilla, patched, renames, lambdas);
		if (renames.isEmpty()) return patched;

		SimpleRemapper remapper = new SimpleRemapper(Opcodes.ASM9, renames);
		Map<String, byte[]> prepared = new TreeMap<>();
		patched.forEach((path, bytes) -> {
			if (!path.endsWith(".class")) {
				prepared.put(path, bytes);
				return;
			}
			String name = path.substring(0, path.length() - 6);
			ClassWriter writer = new ClassWriter(0);
			new ClassReader(bytes).accept(new ClassRemapper(writer, remapper), 0);
			prepared.put(renames.getOrDefault(name, name) + ".class", writer.toByteArray());
		});
		return prepared;
	}

	/** Adds the new names of lambdas to the renames, keyed as {@link SimpleRemapper} takes a method's. */
	private static void lambdas(Map<String, byte[]> vanilla, Map<String, byte[]> patched, Map<String, String> renames, String lambdas)
			throws IOException {
		Map<String, Object> classes;
		try {
			classes = Json.parseObject(lambdas, Integer.MAX_VALUE);
		} catch (JsonException e) {
			throw new IOException("The pairs of the lambdas can't be read: " + e.getMessage(), e);
		}
		for (Map.Entry<String, Object> entry : classes.entrySet()) {
			String type = entry.getKey();
			byte[] after = patched.get(type + ".class");
			byte[] before = vanilla.get(renames.getOrDefault(type, type) + ".class");
			if (!(entry.getValue() instanceof Map<?, ?> pairs) || !(pairs.get("paired") instanceof Map<?, ?> paired)
					|| !(pairs.get("patchedOnly") instanceof List<?> fresh) || after == null) {
				throw new IOException("The pairs of the lambdas don't fit the patched game at " + type + ": make both again");
			}
			rename(type, methods(after), before == null ? Set.of() : methods(before), paired, fresh, renames);
		}
	}

	/** A class's methods as name and descriptor. */
	private static Set<String> methods(byte[] bytes) {
		ClassNode node = NestedClasses.node(bytes, ClassReader.SKIP_CODE);
		Set<String> methods = new TreeSet<>();
		node.methods.forEach(method -> methods.add(method.name + method.desc));
		return methods;
	}

	private static void rename(String type, Set<String> after, Set<String> before, Map<?, ?> paired, List<?> fresh,
			Map<String, String> renames) throws IOException {
		Map<String, String> wanted = new LinkedHashMap<>();
		for (Map.Entry<?, ?> pair : paired.entrySet()) {
			String own = String.valueOf(pair.getKey());
			String games = String.valueOf(pair.getValue());
			if (!after.contains(own) || !before.contains(games)) {
				throw new IOException("The pairs of the lambdas name " + own + " and " + games + " of " + type + ", which aren't both there");
			}
			wanted.put(own, games.substring(0, games.indexOf('(')));
		}
		for (Object own : fresh) {
			String method = String.valueOf(own);
			if (before.contains(method)) wanted.put(method, method.substring(0, method.indexOf('(')) + OWN);
		}
		Set<String> taken = new HashSet<>(after);
		taken.removeAll(wanted.keySet());
		wanted.forEach((method, name) -> {
			String desc = method.substring(method.indexOf('('));
			String free = name;
			while (!taken.add(free + desc)) free += OWN;
			if (!method.equals(free + desc)) renames.put(type + "." + method, free);
		});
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
