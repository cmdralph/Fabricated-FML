package io.github.cmdralph.fabricatedfml.tools;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InnerClassNode;

/**
 * The classes a compiler numbers: anonymous and local classes, and the tables it makes for a switch over an enum. A patch
 * that adds one renumbers those after it, so before two builds are compared the platform's are given the vanilla names.
 */
public final class NestedClasses {
	private static final int TABLE = Opcodes.ACC_STATIC | Opcodes.ACC_FINAL | Opcodes.ACC_SYNTHETIC;

	private NestedClasses() {
	}

	/** Whether a class is anonymous or local, or the table of a switch: its last name starts with a digit. */
	public static boolean isNumbered(String name) {
		int dollar = name.lastIndexOf('$');
		return dollar >= 0 && dollar + 1 < name.length() && Character.isDigit(name.charAt(dollar + 1));
	}

	/** Whether a class is the table of a switch: all it has is a compiler's arrays of numbers, whatever they are called. */
	public static boolean isSwitchMap(ClassNode node) {
		if ((node.access & Opcodes.ACC_SYNTHETIC) == 0 || node.fields.isEmpty()) return false;
		for (FieldNode field : node.fields) {
			if (!field.desc.equals("[I") || (field.access & TABLE) != TABLE) return false;
		}
		return true;
	}

	public static ClassNode node(byte[] bytes, int parsingOptions) {
		ClassNode node = new ClassNode();
		new ClassReader(bytes).accept(node, parsingOptions);
		return node;
	}

	/** The name of the class a nested class's source file is named after. */
	public static String outer(String name) {
		int dollar = name.indexOf('$');
		return dollar < 0 ? name : name.substring(0, dollar);
	}

	/**
	 * The platform's files with each anonymous or local class under the name of its vanilla counterpart: the one made in
	 * the same method, of the same kind, at the same position among those; failing that, of any kind, when the platform
	 * changed what it extends or implements. A numbered class with no counterpart keeps its name, or gets {@code _added}
	 * behind it when vanilla or a counterpart uses that name for something else. The fields for what such a class captures
	 * get the vanilla names too.
	 */
	public static Map<String, byte[]> align(Map<String, byte[]> vanilla, Map<String, byte[]> patched) {
		Map<String, String> pairs = new TreeMap<>();
		pair(vanilla, patched, true, pairs);
		pair(vanilla, patched, false, pairs);
		Set<String> taken = new HashSet<>(pairs.values());
		Map<String, String> renames = new TreeMap<>();
		pairs.forEach((name, original) -> {
			if (!name.equals(original)) renames.put(name, original);
		});
		patched.forEach((path, bytes) -> {
			if (!path.endsWith(".class")) return;
			String name = path.substring(0, path.length() - 6);
			if (!isNumbered(name) || pairs.containsKey(name)) return;
			// A switch table stands for vanilla's table of the same name; anything else there is another class.
			boolean bothTables = vanilla.containsKey(path) && isSwitchMap(vanilla.get(path)) && isSwitchMap(bytes);
			if (taken.contains(name) || vanilla.containsKey(path) && !bothTables) renames.put(name, name + "_added");
		});
		return CapturedFields.align(vanilla, renames.isEmpty() ? patched : rename(patched, renames));
	}

	public static boolean isSwitchMap(byte[] bytes) {
		return isSwitchMap(node(bytes, ClassReader.SKIP_CODE));
	}

	/**
	 * Pairs the classes not paired yet that were made in the same place, in the order of their numbers.
	 *
	 * @param strict whether they must also extend and implement the same
	 * @param pairs  the platform's names to vanilla's, added to
	 */
	private static void pair(Map<String, byte[]> vanilla, Map<String, byte[]> patched, boolean strict, Map<String, String> pairs) {
		Map<String, List<String>> before = group(vanilla, strict, new HashSet<>(pairs.values()));
		group(patched, strict, pairs.keySet()).forEach((key, names) -> {
			List<String> originals = before.getOrDefault(key, List.of());
			for (int i = 0; i < Math.min(names.size(), originals.size()); i++) pairs.put(names.get(i), originals.get(i));
		});
	}

	private static Map<String, List<String>> group(Map<String, byte[]> files, boolean strict, Set<String> done) {
		Map<String, List<String>> groups = new TreeMap<>();
		files.forEach((path, bytes) -> {
			if (!path.endsWith(".class")) return;
			String name = path.substring(0, path.length() - 6);
			if (!isNumbered(name) || done.contains(name)) return;
			ClassNode node = node(bytes, ClassReader.SKIP_CODE);
			if (isSwitchMap(node)) return;
			String local = "";
			for (InnerClassNode inner : node.innerClasses) {
				if (inner.name.equals(node.name) && inner.innerName != null) local = inner.innerName;
			}
			List<String> interfaces = new ArrayList<>(node.interfaces);
			Collections.sort(interfaces);
			String key = String.join(" ", outer(name), String.valueOf(node.outerClass),
					node.outerMethod + String.valueOf(node.outerMethodDesc), local, strict ? node.superName + interfaces : "");
			groups.computeIfAbsent(key, ignored -> new ArrayList<>()).add(name);
		});
		// By number, not by spelling: $10 comes after $2.
		Comparator<String> numbered = Comparator.comparing((String name) -> name.length()).thenComparing(Comparator.naturalOrder());
		groups.values().forEach(names -> names.sort(numbered));
		return groups;
	}

	/**
	 * Every class file with classes and fields renamed, wherever it refers to them.
	 *
	 * @param renames by class, or by field as {@code class.name}, the new name
	 */
	static Map<String, byte[]> rename(Map<String, byte[]> files, Map<String, String> renames) {
		Map<String, byte[]> renamed = new HashMap<>();
		SimpleRemapper remapper = new SimpleRemapper(Opcodes.ASM9, renames);
		files.forEach((path, bytes) -> {
			if (!path.endsWith(".class")) {
				renamed.put(path, bytes);
				return;
			}
			String name = path.substring(0, path.length() - 6);
			ClassWriter writer = new ClassWriter(0);
			new ClassReader(bytes).accept(new ClassRemapper(writer, remapper), 0);
			renamed.put(renames.getOrDefault(name, name) + ".class", writer.toByteArray());
		});
		return new TreeMap<>(renamed);
	}
}
