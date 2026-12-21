package io.github.cmdralph.fabricatedfml.tools;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;

/**
 * Drops what needs something that isn't there after the change: a taken constructor, or a field's first value. Dropping
 * one can take away what another needs, so it repeats until nothing changes.
 */
final class Links {
	private final Platform platform;
	private final List<ClassMembers> classes;
	private final Set<String> added;

	private ClassIndex index;
	private Map<String, ClassMembers> byName;

	/** @param added the whole classes that are copied into the game */
	private Links(Platform platform, List<ClassMembers> classes, Set<String> added) {
		this.platform = platform;
		this.classes = classes;
		this.added = added;
	}

	static void prune(Platform platform, List<ClassMembers> classes, Set<String> added) {
		Links links = new Links(platform, classes, added);
		boolean changed = true;
		while (changed) changed = links.pass();
	}

	private boolean pass() {
		byName = new TreeMap<>();
		Map<String, List<String>> members = new TreeMap<>();
		for (ClassMembers taken : classes) {
			byName.put(taken.vanilla.name, taken);
			List<String> names = new ArrayList<>();
			taken.methods.forEach(method -> names.add(method.name + method.desc));
			taken.fields.forEach(field -> names.add(field.name + ":" + field.desc));
			members.put(taken.vanilla.name, names);
		}
		index = platform.atRuntime(added, members);
		boolean changed = false;
		for (ClassMembers taken : classes) {
			for (Map.Entry<MethodNode, List<MethodNode>> constructor : List.copyOf(taken.constructors.entrySet())) {
				List<MethodNode> code = new ArrayList<>(List.of(constructor.getKey()));
				code.addAll(constructor.getValue());
				String missing = code.stream().map(body -> missing(taken, constructor.getValue(), References.of(body)))
						.filter(found -> found != null).findFirst().orElse(null);
				if (missing != null) {
					taken.constructors.remove(constructor.getKey());
					taken.leftOut.add(new LeftOut(taken.key(constructor.getKey().name + constructor.getKey().desc), LeftOut.Reason.UNRESOLVED,
							missing));
					changed = true;
				}
			}
			changed |= values(taken, taken.values) | values(taken, taken.staticValues);
		}
		return changed;
	}

	private boolean values(ClassMembers taken, Map<String, List<AbstractInsnNode>> values) {
		boolean changed = false;
		for (Map.Entry<String, List<AbstractInsnNode>> value : List.copyOf(values.entrySet())) {
			MethodNode code = new MethodNode();
			value.getValue().forEach(insn -> code.instructions.add(insn.clone(Map.of())));
			String missing = missing(taken, List.of(), References.of(code));
			if (missing == null) continue;
			values.remove(value.getKey());
			taken.drop(value.getKey(), "its value needs " + missing + ", which isn't there");
			changed = true;
		}
		return changed;
	}

	/** The first of the references that leads nowhere, or null. */
	private String missing(ClassMembers from, List<MethodNode> lambdas, List<References.Reference> references) {
		for (References.Reference reference : references) {
			String owner = reference.owner();
			// Only the game changes; the platform, the libraries and the JDK are as the code was compiled against.
			if (!PlatformTweaks.TWEAKABLE.test(owner)) continue;
			String name = reference.name();
			boolean found;
			if (name == null) {
				found = index.contains(owner);
			} else if (owner.equals(from.vanilla.name)
					&& lambdas.stream().anyMatch(lambda -> lambda.name.equals(name) && lambda.desc.equals(reference.desc()))) {
				found = true;
			} else if (name.equals("<init>")) {
				ClassIndex.ClassInfo info = index.get(owner);
				ClassMembers target = byName.get(owner);
				found = info != null && info.methods().containsKey(name + reference.desc()) || target != null
						&& target.constructors.keySet().stream().anyMatch(constructor -> constructor.desc.equals(reference.desc()));
			} else if (reference.desc().startsWith("(")) {
				found = index.resolveMethod(owner, name + reference.desc()) != ClassIndex.Resolution.MISSING;
			} else {
				found = index.resolveField(owner, name + ":" + reference.desc()) != ClassIndex.Resolution.MISSING;
			}
			if (!found) return name == null ? owner : owner + "." + name + (reference.desc().startsWith("(") ? "" : ":") + reference.desc();
		}
		return null;
	}
}
