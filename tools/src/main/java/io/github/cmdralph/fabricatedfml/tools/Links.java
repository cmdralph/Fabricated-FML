package io.github.cmdralph.fabricatedfml.tools;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.objectweb.asm.tree.FieldNode;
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
	private final Set<String> byHand;

	private ClassIndex index;
	private Map<String, ClassMembers> byName;

	/**
	 * @param added  the whole classes that are copied into the game
	 * @param byHand the members our own mixins add
	 */
	private Links(Platform platform, List<ClassMembers> classes, Set<String> added, Set<String> byHand) {
		this.platform = platform;
		this.classes = classes;
		this.added = added;
		this.byHand = byHand;
	}

	static void prune(Platform platform, List<ClassMembers> classes, Set<String> added, Set<String> byHand) {
		Links links = new Links(platform, classes, added, byHand);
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
		for (String key : byHand) members.computeIfAbsent(key.substring(0, key.indexOf('#')), name -> new ArrayList<>()).add(key.substring(key.indexOf('#') + 1));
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
			changed |= values(taken) | methods(taken);
		}
		return changed;
	}

	/** A method that would only fail inside is better missing: then what calls it can be told. */
	private boolean methods(ClassMembers taken) {
		boolean changed = false;
		for (MethodNode method : List.copyOf(taken.methods)) {
			// Its bridges have gone with a method that was dropped before them.
			if (!taken.methods.contains(method)) continue;
			String missing = missing(taken, References.withLambdas(taken.patched, method));
			if (missing == null) continue;
			taken.drop(method, missing);
			changed = true;
		}
		return changed;
	}

	private boolean values(ClassMembers taken) {
		boolean changed = false;
		for (FieldNode field : List.copyOf(taken.fields)) {
			String missing = taken.valueCode(field.name).stream().map(code -> missing(taken, code)).filter(found -> found != null).findFirst().orElse(null);
			if (missing == null) continue;
			taken.drop(field.name, "its value needs " + missing + ", which isn't there");
			changed = true;
		}
		return changed;
	}

	/** The first thing a method, its lambdas or the classes they bring along need that isn't there, or null. */
	private String missing(ClassMembers taken, List<MethodNode> code) {
		Set<String> used = new TreeSet<>();
		taken.collect(code, used, new TreeMap<>());
		List<MethodNode> all = new ArrayList<>(code);
		for (String helper : used) {
			if (!NestedClasses.isSwitchMap(taken.helper(helper))) all.addAll(taken.helper(helper).methods);
		}
		return all.stream().map(body -> missing(taken, code.subList(1, code.size()), References.of(body).stream()
				.filter(reference -> !used.contains(reference.owner())).toList())).filter(found -> found != null).findFirst().orElse(null);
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
			} else {
				boolean method = reference.desc().startsWith("(");
				String member = name + (method ? "" : ":") + reference.desc();
				ClassIndex.Resolution resolution = method ? index.resolveMethod(owner, member) : index.resolveField(owner, member);
				// A supertype nothing here knows could have anything, but not what the platform added to a class of the game.
				found = resolution == ClassIndex.Resolution.FOUND || resolution == ClassIndex.Resolution.UNKNOWN && !ofTheGame(owner, member);
			}
			if (!found) return name == null ? owner : owner + "." + name + (reference.desc().startsWith("(") ? "" : ":") + reference.desc();
		}
		return null;
	}

	/** Whether the patched game has the member, and declares it in a class of the game. */
	private boolean ofTheGame(String owner, String member) {
		String declarer = declarer(platform.patchedGame, owner, member);
		return declarer != null && PlatformTweaks.TWEAKABLE.test(declarer);
	}

	/** The class that declares the member, looked for from the owner up; null when no class that is known does. */
	static String declarer(ClassIndex classes, String owner, String member) {
		ClassIndex.ClassInfo info = classes.get(owner);
		if (info == null) return null;
		boolean method = member.indexOf('(') >= 0;
		if ((method ? info.methods() : info.fields()).containsKey(member)) return owner;
		// The JVM looks for a method in the superclasses first, and for a field in the interfaces.
		List<String> above = new ArrayList<>(info.interfaces());
		if (info.superName() != null) above.add(method ? 0 : above.size(), info.superName());
		for (String type : above) {
			String found = declarer(classes, type, member);
			if (found != null) return found;
		}
		return null;
	}
}
