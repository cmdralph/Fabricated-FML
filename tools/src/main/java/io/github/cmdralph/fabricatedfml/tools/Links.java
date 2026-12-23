package io.github.cmdralph.fabricatedfml.tools;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.access.ClassTweaks;
import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;

/**
 * Drops what needs something that isn't there after the change, or that it can't reach there: a method, a constructor, a
 * field's first value or an added class. Dropping one can take away what another needs, so it repeats until nothing
 * changes.
 */
public final class Links {
	private final Platform platform;
	private final List<ClassMembers> classes;
	private final AddedClasses added;
	private final Set<String> byHand;
	private final Map<String, Set<String>> hooked;

	private ClassIndex index;
	private Access access;
	private Map<String, ClassMembers> byName;

	/** What keeps code from running: something that isn't there, or that it can't reach. */
	private record Fault(LeftOut.Reason reason, String detail) {
	}

	private Links(Platform platform, List<ClassMembers> classes, AddedClasses added, Set<String> byHand, Map<String, Set<String>> hooked) {
		this.hooked = hooked;
		this.platform = platform;
		this.classes = classes;
		this.added = added;
		this.byHand = byHand;
	}

	/**
	 * @param added  the whole classes that are copied into the game
	 * @param byHand the members our own mixins add
	 * @param hooked the methods and constructors the hooks bring, by class
	 * @return what has to be opened for what stays
	 */
	static ClassTweaks prune(Platform platform, List<ClassMembers> classes, AddedClasses added, Set<String> byHand,
			Map<String, Set<String>> hooked) {
		Links links = new Links(platform, classes, added, byHand, hooked);
		boolean changed = true;
		while (changed) changed = links.pass();
		// Nothing was dropped in the last pass, so it saw exactly what stays.
		return links.access.open;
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
		hooked.forEach((name, methods) -> members.computeIfAbsent(name, key -> new ArrayList<>()).addAll(methods));
		index = platform.atRuntime(Set.copyOf(added.taken), members);
		access = new Access(platform, index);
		boolean changed = added.prune(access);
		for (ClassMembers taken : classes) {
			for (Map.Entry<MethodNode, List<MethodNode>> constructor : List.copyOf(taken.constructors.entrySet())) {
				List<MethodNode> code = new ArrayList<>(List.of(constructor.getKey()));
				code.addAll(constructor.getValue());
				Fault fault = fault(taken, code);
				if (fault != null) {
					taken.constructors.remove(constructor.getKey());
					taken.recount();
					taken.leftOut.add(new LeftOut(taken.key(constructor.getKey().name + constructor.getKey().desc), fault.reason(),
							fault.detail()));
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
			Fault fault = fault(taken, References.withLambdas(taken.patched, method));
			if (fault == null) continue;
			taken.drop(method, fault.reason(), fault.detail());
			changed = true;
		}
		return changed;
	}

	private boolean values(ClassMembers taken) {
		boolean changed = false;
		for (FieldNode field : List.copyOf(taken.fields)) {
			Fault fault = taken.valueCode(field.name).stream().map(code -> fault(taken, code)).filter(found -> found != null).findFirst().orElse(null);
			if (fault == null) continue;
			String why = fault.reason() == LeftOut.Reason.INACCESSIBLE ? ", which it can't reach" : ", which isn't there";
			taken.drop(field.name, "its value needs " + fault.detail() + why);
			changed = true;
		}
		for (FieldNode field : List.copyOf(taken.fields)) {
			String early = taken.readTooEarly(field.name);
			if (early == null) continue;
			taken.drop(field.name, "its value reads " + early + ", which is set only later");
			changed = true;
		}
		return changed;
	}

	/** The first thing that keeps a method, its lambdas or the classes they bring along from running, or null. */
	private Fault fault(ClassMembers taken, List<MethodNode> code) {
		Set<String> used = new TreeSet<>();
		taken.collect(code, used, new TreeMap<>());
		List<ClassNode> helpers = used.stream().map(taken::helper).filter(helper -> !NestedClasses.isSwitchMap(helper)).toList();
		List<MethodNode> all = new ArrayList<>(code);
		helpers.forEach(helper -> all.addAll(helper.methods));
		String missing = all.stream().map(body -> missing(taken, code.subList(1, code.size()), References.of(body).stream()
				.filter(reference -> !used.contains(reference.owner())).toList())).filter(found -> found != null).findFirst().orElse(null);
		if (missing != null) return new Fault(LeftOut.Reason.UNRESOLVED, missing);
		String target = taken.vanilla.name;
		String closed = access.refusal(access.target(target), code, used);
		for (ClassNode helper : helpers) {
			Access.From from = access.carried(helper, target);
			if (closed == null) closed = access.refusal(from, helper);
			if (closed == null) closed = access.refusal(from, helper.methods, used);
		}
		return closed == null ? null : new Fault(LeftOut.Reason.INACCESSIBLE, closed);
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
	public static String declarer(ClassIndex classes, String owner, String member) {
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
