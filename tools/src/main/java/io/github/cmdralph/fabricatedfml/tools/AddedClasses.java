package io.github.cmdralph.fabricatedfml.tools;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * The whole classes a patch adds, nested in vanilla's. They keep their names and are copied as they are, except that a
 * switch table they share with vanilla's code is given to them as a copy of their own.
 */
final class AddedClasses {
	/** The files by internal name, and the added classes among them. */
	final Map<String, byte[]> files = new TreeMap<>();
	final List<String> taken = new ArrayList<>();
	final List<LeftOut> leftOut = new ArrayList<>();

	private final Platform platform;
	private final Map<String, Written> written = new TreeMap<>();

	/**
	 * What one added class is made of: itself and those inside it, the switch tables it reads under their old names, and
	 * the files written for it.
	 */
	private record Written(Collection<ClassNode> classes, Set<String> tables, Set<String> files) {
	}

	private AddedClasses(Platform platform) {
		this.platform = platform;
	}

	static AddedClasses of(Platform platform) throws IOException {
		AddedClasses classes = new AddedClasses(platform);
		for (String name : platform.addedClasses) classes.add(name);
		return classes;
	}

	private void add(String name) throws IOException {
		String simple = name.substring(name.lastIndexOf('$') + 1);
		if (!platform.patch(name).writesClass(simple)) {
			leftOut.add(new LeftOut(name, LeftOut.Reason.NOT_WHOLLY_ADDED, null));
			return;
		}
		// The class and the anonymous and local classes written inside it.
		Map<String, ClassNode> own = new LinkedHashMap<>();
		own.put(name, node(name));
		for (String path : platform.patched.keySet()) {
			if (path.startsWith(name + "$") && path.endsWith(".class") && NestedClasses.isNumbered(path.substring(0, path.length() - 6))) {
				own.put(path.substring(0, path.length() - 6), node(path.substring(0, path.length() - 6)));
			}
		}
		CopiedCode copied = new CopiedCode(platform.nest(name));
		for (ClassNode node : own.values()) {
			for (MethodNode method : node.methods) {
				String copy = copied.find(node, method);
				if (copy != null) {
					leftOut.add(new LeftOut(name, LeftOut.Reason.VANILLA_CODE, method.name + method.desc + ": " + copy));
					return;
				}
			}
		}
		Map<String, String> tables = new TreeMap<>();
		Map<String, Set<String>> fields = new TreeMap<>();
		for (ClassNode node : own.values()) {
			for (MethodNode method : node.methods) {
				for (References.Reference reference : References.of(method)) {
					String owner = reference.owner();
					if (reference.name() == null || !NestedClasses.isNumbered(owner) || own.containsKey(owner)
							|| !platform.patched.containsKey(owner + ".class") || !NestedClasses.isSwitchMap(node(owner))) {
						continue;
					}
					tables.put(owner, name + "$" + (tables.size() + 1) + "Switches");
					fields.computeIfAbsent(owner, ignored -> new TreeSet<>()).add(reference.name());
				}
			}
		}
		tables.forEach((table, renamed) -> files.put(renamed, SwitchMaps.only(node(table), renamed, fields.get(table), null)));
		own.forEach((owner, node) -> files.put(owner, tables.isEmpty() ? platform.patched.get(owner + ".class") : write(node, tables)));
		Set<String> names = new HashSet<>(own.keySet());
		names.addAll(tables.values());
		written.put(name, new Written(own.values(), tables.keySet(), names));
		taken.add(name);
	}

	/** Takes back the classes that name what they can't reach from where they are. Returns whether there was one. */
	boolean prune(Access access) {
		boolean changed = false;
		for (String name : List.copyOf(taken)) {
			Written one = written.get(name);
			String closed = one.classes().stream().map(node -> {
				Access.From from = access.added(node, node.name.equals(name));
				String why = access.refusal(from, node);
				return why != null ? why : access.refusal(from, node.methods, one.tables());
			}).filter(Objects::nonNull).findFirst().orElse(null);
			if (closed == null) continue;
			taken.remove(name);
			files.keySet().removeAll(one.files());
			leftOut.add(new LeftOut(name, LeftOut.Reason.INACCESSIBLE, closed));
			changed = true;
		}
		return changed;
	}

	/** The class file, with names replaced as {@link SimpleRemapper} takes them. */
	static byte[] write(ClassNode node, Map<String, String> renames) {
		ClassWriter writer = new ClassWriter(0);
		node.accept(new ClassRemapper(writer, new SimpleRemapper(Opcodes.ASM9, renames)));
		return writer.toByteArray();
	}

	private ClassNode node(String name) {
		return NestedClasses.node(platform.patched.get(name + ".class"), 0);
	}
}
