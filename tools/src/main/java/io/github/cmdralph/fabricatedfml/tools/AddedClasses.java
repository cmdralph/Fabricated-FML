package io.github.cmdralph.fabricatedfml.tools;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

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
		tables.forEach((table, renamed) -> files.put(renamed, SwitchMaps.only(node(table), renamed, fields.get(table))));
		own.forEach((owner, node) -> files.put(owner, tables.isEmpty() ? platform.patched.get(owner + ".class") : MixinWriter.write(node, tables)));
		taken.add(name);
	}

	private ClassNode node(String name) {
		return NestedClasses.node(platform.patched.get(name + ".class"), 0);
	}
}
