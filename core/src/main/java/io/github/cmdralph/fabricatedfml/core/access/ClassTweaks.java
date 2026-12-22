package io.github.cmdralph.fabricatedfml.core.access;

import java.util.Arrays;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.objectweb.asm.Opcodes;

/**
 * The directives of a class tweaker file, and what they make of a class's access flags. Fabric Loader applies the file
 * itself; this model writes it and lets the link checker see the game as it will be.
 */
public final class ClassTweaks {
	private static final int VISIBILITY = Opcodes.ACC_PUBLIC | Opcodes.ACC_PROTECTED | Opcodes.ACC_PRIVATE;

	private final Set<String> accessible = new TreeSet<>();
	private final Set<String> extendable = new TreeSet<>();
	private final Set<String> mutable = new TreeSet<>();
	private final Map<String, Set<String>> interfaces = new TreeMap<>();

	private static String member(String owner, String name, String desc) {
		return owner + '\t' + name + '\t' + desc;
	}

	public void accessibleClass(String name) {
		accessible.add("class\t" + name);
	}

	/** Also makes a sealed class open. */
	public void extendableClass(String name) {
		extendable.add("class\t" + name);
	}

	public void accessibleMethod(String owner, String name, String desc) {
		accessible.add("method\t" + member(owner, name, desc));
	}

	public void extendableMethod(String owner, String name, String desc) {
		extendable.add("method\t" + member(owner, name, desc));
	}

	public void accessibleField(String owner, String name, String desc) {
		accessible.add("field\t" + member(owner, name, desc));
	}

	public void mutableField(String owner, String name, String desc) {
		mutable.add("field\t" + member(owner, name, desc));
	}

	/** @param type an interface's internal name, with its type arguments in signature form where it has any */
	public void addInterface(String target, String type) {
		// Sorted, as the rest is: Fabric Loader hands mods over in no set order.
		interfaces.computeIfAbsent(target, key -> new TreeSet<>()).add(type);
	}

	public void addAll(ClassTweaks other) {
		accessible.addAll(other.accessible);
		extendable.addAll(other.extendable);
		mutable.addAll(other.mutable);
		other.interfaces.forEach((target, types) -> types.forEach(type -> addInterface(target, type)));
	}

	public boolean isEmpty() {
		return accessible.isEmpty() && extendable.isEmpty() && mutable.isEmpty() && interfaces.isEmpty();
	}

	/** All directives, without what they do. */
	public List<String> lines() {
		List<String> lines = new ArrayList<>();
		for (Set<String> some : List.of(accessible, extendable, mutable)) lines.addAll(some);
		interfaces.values().forEach(lines::addAll);
		return lines;
	}

	/** The interfaces added to a class, by internal name. */
	public List<String> interfacesOf(String target) {
		List<String> names = new ArrayList<>();
		for (String type : interfaces.getOrDefault(target, Set.of())) names.add(rawName(type));
		return names;
	}

	private static String rawName(String type) {
		int generics = type.indexOf('<');
		return generics < 0 ? type : type.substring(0, generics);
	}

	public int classAccess(String name, int access) {
		int result = access;
		if (accessible.contains("class\t" + name) || extendable.contains("class\t" + name)) result = visibility(result, Opcodes.ACC_PUBLIC);
		return extendable.contains("class\t" + name) ? result & ~Opcodes.ACC_FINAL : result;
	}

	public int methodAccess(String owner, String name, String desc, int access) {
		String key = "method\t" + member(owner, name, desc);
		if (accessible.contains(key)) {
			boolean stays = extendable.contains(key);
			// Fabric makes a private method it opens final, unless it is extendable too.
			boolean closes = !stays && (access & Opcodes.ACC_PRIVATE) != 0 && (access & Opcodes.ACC_STATIC) == 0 && !name.equals("<init>");
			int open = visibility(access, Opcodes.ACC_PUBLIC);
			return stays ? open & ~Opcodes.ACC_FINAL : closes ? open | Opcodes.ACC_FINAL : open;
		}
		if (!extendable.contains(key)) return access;
		int open = (access & Opcodes.ACC_PUBLIC) != 0 ? access : visibility(access, Opcodes.ACC_PROTECTED);
		return open & ~Opcodes.ACC_FINAL;
	}

	public int fieldAccess(String owner, String name, String desc, int access) {
		String key = "field\t" + member(owner, name, desc);
		int result = accessible.contains(key) ? visibility(access, Opcodes.ACC_PUBLIC) : access;
		return mutable.contains(key) ? result & ~Opcodes.ACC_FINAL : result;
	}

	private static int visibility(int access, int wanted) {
		return access & ~VISIBILITY | wanted;
	}

	/** The file's text: the same directives always give the same bytes. */
	public String write(String namespace) {
		StringBuilder out = new StringBuilder("classTweaker\tv1\t").append(namespace).append('\n');
		for (String line : accessible) out.append("accessible\t").append(line).append('\n');
		for (String line : extendable) out.append("extendable\t").append(line).append('\n');
		for (String line : mutable) out.append("mutable\t").append(line).append('\n');
		interfaces.forEach((target, types) -> types.forEach(type ->
				out.append("inject-interface\t").append(target).append('\t').append(type).append('\n')));
		return out.toString();
	}

	/**
	 * Reads the class tweaker or access widener of a Fabric mod, which Fabric Loader checks itself: what this can't make
	 * sense of is passed over.
	 */
	public static ClassTweaks readFabrics(String text) {
		ClassTweaks tweaks = new ClassTweaks();
		text.lines().skip(1).forEach(line -> {
			int comment = line.indexOf('#');
			String[] words = (comment < 0 ? line : line.substring(0, comment)).trim().split("\\s+");
			if (words.length < 3) return;
			String rest = String.join("\t", Arrays.asList(words).subList(1, words.length));
			// Transitive ones also count for mods that are compiled against this one, which changes nothing here.
			switch (words[0].startsWith("transitive-") ? words[0].substring("transitive-".length()) : words[0]) {
				case "accessible" -> tweaks.accessible.add(rest);
				case "extendable" -> tweaks.extendable.add(rest);
				case "mutable" -> tweaks.mutable.add(rest);
				case "inject-interface" -> tweaks.addInterface(words[1], words[2]);
				default -> { }
			}
		});
		return tweaks;
	}

	/** Reads what {@link #write} wrote. */
	public static ClassTweaks read(String text) {
		ClassTweaks tweaks = new ClassTweaks();
		List<String> lines = text.lines().toList();
		if (lines.isEmpty() || !lines.get(0).startsWith("classTweaker\t")) throw new IllegalArgumentException("No class tweaker file");
		for (String line : lines.subList(1, lines.size())) {
			if (line.isBlank() || line.startsWith("#")) continue;
			String[] words = line.split("\t", 2);
			if (words.length < 2) throw new IllegalArgumentException("Not a class tweaker line: " + line);
			switch (words[0]) {
				case "accessible" -> tweaks.accessible.add(words[1]);
				case "extendable" -> tweaks.extendable.add(words[1]);
				case "mutable" -> tweaks.mutable.add(words[1]);
				case "inject-interface" -> {
					String[] pair = words[1].split("\t");
					tweaks.addInterface(pair[0], pair[1]);
				}
				default -> throw new IllegalArgumentException("Not a class tweaker line: " + line);
			}
		}
		return tweaks;
	}
}
