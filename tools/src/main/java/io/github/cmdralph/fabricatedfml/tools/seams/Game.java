package io.github.cmdralph.fabricatedfml.tools.seams;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;
import io.github.cmdralph.fabricatedfml.tools.FieldGetters;
import io.github.cmdralph.fabricatedfml.tools.Jars;
import io.github.cmdralph.fabricatedfml.tools.NestedClasses;
import io.github.cmdralph.fabricatedfml.tools.Options;
import io.github.cmdralph.fabricatedfml.tools.PatchedClasses;
import io.github.cmdralph.fabricatedfml.tools.References;

/**
 * The game before and after the platform's patches, and the platform's own classes. The patched classes are under
 * vanilla's names for the anonymous and local ones.
 */
final class Game {
	/** What NeoForge's extension interfaces are named, unlike Forge's extension types. */
	private static final String EXTENSION = "Extension";

	/** The names of the platform whose game this is. */
	final Vocabulary vocabulary;
	final Map<String, byte[]> vanilla;
	final Map<String, byte[]> patched;
	private final Map<String, byte[]> platform;
	/** Vanilla alone. */
	private final ClassIndex before;
	/** The patched game with the platform. */
	final ClassIndex after;
	private final Map<String, ClassNode> nodes = new HashMap<>();
	private final Map<String, ClassNode> vanillaNodes = new HashMap<>();
	/** The platform's extension types the patches put on vanilla classes, and those classes. */
	private final Map<String, Set<String>> extensions = new TreeMap<>();
	/** By a vanilla class, the platform's class that the patches give it for a superclass. */
	private final Map<String, String> superclasses = new HashMap<>();
	/** The game's own getters that a method asks where vanilla's reads the field, by {@code class#name(args)ret}. */
	private final Map<String, Set<String>> asked;
	/** The game classes with an added method, by its {@code name(args)ret}; filled when first asked. */
	private Map<String, Set<String>> overriding;
	/** By method, as {@code class.name(args)ret}, what {@link #handedOut} tells of it. */
	private final Map<String, Set<String>> handedOut = new HashMap<>();

	Game(Vocabulary vocabulary, Map<String, byte[]> vanilla, PatchedClasses patched, Map<String, byte[]> platform) {
		this.vocabulary = vocabulary;
		this.vanilla = vanilla;
		this.patched = NestedClasses.align(vanilla, patched.files());
		this.asked = vocabulary.does(Vocabulary.Habit.GETTERS_IN_PLACE) ? FieldGetters.asked(vanilla, this.patched) : patched.asked();
		this.platform = platform;
		this.before = new ClassIndex(name -> this.vanilla.get(name + ".class"));
		this.after = new ClassIndex(this::bytes);
		findExtensions();
	}

	/** The game and the platform as the programs' options name them; Forge's jars are given as NeoForge's are. */
	static Game read(Options options, Map<String, byte[]> more) throws IOException {
		Vocabulary vocabulary = Vocabulary.of(options);
		Map<String, byte[]> platform = Jars.read(options.paths("platform"));
		platform.putAll(more);
		Map<String, byte[]> vanilla = Jars.read(options.paths("vanilla"));
		PatchedClasses patched = PatchedClasses.of(vanilla, Jars.read(List.of(options.path("patched"))), platform);
		return new Game(vocabulary, vanilla, patched, platform);
	}

	private byte[] bytes(String name) {
		byte[] bytes = patched.get(name + ".class");
		return bytes != null ? bytes : platform.get(name + ".class");
	}

	/**
	 * The getters, as {@code name(args)ret}, that a method and the lambdas it makes ask where vanilla's reads the field.
	 * They return just that, so it matters only for a mod's subclass that has its own.
	 */
	Set<String> asked(ClassNode owner, MethodNode method) {
		Set<String> found = new TreeSet<>();
		for (MethodNode one : References.withLambdas(owner, method)) found.addAll(asked.getOrDefault(owner.name + "#" + one.name + one.desc, Set.of()));
		return found;
	}

	boolean isGame(String name) {
		return patched.containsKey(name + ".class");
	}

	boolean isVanilla(String name) {
		return vanilla.containsKey(name + ".class");
	}

	/** The classes of the platform's jars, sorted. */
	Set<String> platformClasses() {
		Set<String> names = new TreeSet<>();
		for (String path : platform.keySet()) {
			if (path.startsWith(vocabulary.platform()) && path.endsWith(".class")) names.add(path.substring(0, path.length() - 6));
		}
		return names;
	}

	/** A class of the patched game or the platform, with its code; null when neither has it. */
	ClassNode node(String name) {
		ClassNode known = nodes.get(name);
		if (known != null) return known;
		byte[] bytes = bytes(name);
		if (bytes == null) return null;
		ClassNode node = new ClassNode();
		new ClassReader(bytes).accept(node, ClassReader.SKIP_FRAMES);
		nodes.put(name, node);
		return node;
	}

	/** An anonymous or local class that vanilla doesn't have, so that it is part of what makes it. */
	ClassNode addedAnonymous(String name) {
		return NestedClasses.isNumbered(name) && !isVanilla(name) ? node(name) : null;
	}

	MethodNode method(String owner, String name, String desc) {
		ClassNode node = node(owner);
		if (node == null) return null;
		for (MethodNode method : node.methods) {
			if (method.name.equals(name) && method.desc.equals(desc)) return method;
		}
		return null;
	}

	FieldNode field(String owner, String name, String desc) {
		ClassNode node = node(owner);
		if (node == null) return null;
		for (FieldNode field : node.fields) {
			if (field.name.equals(name) && field.desc.equals(desc)) return field;
		}
		return null;
	}

	/** The class of the patched game or the platform that declares what a reference names; null when none does. */
	String declarer(Ref ref) {
		if (ref.isConstructor()) return method(ref.owner(), ref.name(), ref.desc()) == null ? null : ref.owner();
		Deque<String> queue = new ArrayDeque<>(List.of(ref.owner()));
		Set<String> seen = new HashSet<>();
		while (!queue.isEmpty()) {
			String name = queue.poll();
			if (!seen.add(name)) continue;
			ClassIndex.ClassInfo info = after.get(name);
			if (info == null) continue;
			if (ref.isMethod() ? info.methods().containsKey(ref.name() + ref.desc()) : info.fields().containsKey(ref.name() + ":" + ref.desc())) {
				return name;
			}
			if (info.superName() != null) queue.add(info.superName());
			queue.addAll(info.interfaces());
		}
		return null;
	}

	/**
	 * The class of vanilla's that declares a field, looked for from a class up, whether or not the patches leave it there;
	 * null when vanilla has none, or only the compiler's own in a class without a name, which the class around it fills.
	 *
	 * @param field as {@code name:desc}
	 */
	String vanillaDeclarer(String owner, String field) {
		Deque<String> queue = new ArrayDeque<>(List.of(owner));
		Set<String> seen = new HashSet<>();
		while (!queue.isEmpty()) {
			String name = queue.poll();
			ClassIndex.ClassInfo info = seen.add(name) ? before.get(name) : null;
			if (info == null) continue;
			Integer access = info.fields().get(field);
			if (access != null) return (access & Opcodes.ACC_SYNTHETIC) == 0 || !NestedClasses.isNumbered(name) ? name : null;
			if (info.superName() != null) queue.add(info.superName());
			queue.addAll(info.interfaces());
		}
		return null;
	}

	/** A class as vanilla has it; null when it doesn't. */
	ClassIndex.ClassInfo vanillaClass(String name) {
		return before.get(name);
	}

	/** A class of vanilla's, with its code; null when it has none of the name. */
	ClassNode vanillaNode(String name) {
		ClassNode known = vanillaNodes.get(name);
		if (known != null) return known;
		byte[] bytes = vanilla.get(name + ".class");
		if (bytes == null) return null;
		ClassNode node = new ClassNode();
		new ClassReader(bytes).accept(node, ClassReader.SKIP_FRAMES);
		vanillaNodes.put(name, node);
		return node;
	}

	/** A reference by the class that declares what it names, so that two that mean the same read the same. */
	Ref canonical(Ref ref) {
		String declarer = declarer(ref);
		return declarer == null ? ref : new Ref(ref.opcode(), declarer, ref.name(), ref.desc());
	}

	/** Whether vanilla's hierarchy of a class has a method as {@code name(args)ret}. */
	boolean vanillaHasMethod(String owner, String method) {
		return before.resolveMethod(owner, method) == ClassIndex.Resolution.FOUND;
	}

	/** Whether a reference is to something of a game class that only the patches put there. */
	boolean isAdded(Ref ref) {
		if (!isGame(ref.owner())) return false;
		if (ref.isConstructor()) {
			if (NestedClasses.isNumbered(ref.owner())) return false;
			ClassIndex.ClassInfo info = before.get(ref.owner());
			if (info == null) return true;
			return !info.methods().containsKey(ref.name() + ref.desc());
		}
		ClassIndex.Resolution inVanilla = ref.isMethod() ? before.resolveMethod(ref.owner(), ref.name() + ref.desc())
				: before.resolveField(ref.owner(), ref.name() + ":" + ref.desc());
		if (inVanilla == ClassIndex.Resolution.FOUND) return false;
		String declarer = declarer(ref);
		if (declarer == null) return false;
		ClassIndex.ClassInfo info = after.get(declarer);
		int access = ref.isMethod() ? info.methods().get(ref.name() + ref.desc()) : info.fields().get(ref.name() + ":" + ref.desc());
		return (access & Opcodes.ACC_SYNTHETIC) == 0;
	}

	/** Whether a reference leads to the platform: to its classes, or to what its patches add to the game's. */
	boolean leadsToPlatform(Ref ref) {
		// What an added anonymous class has of its own is part of the method that makes it.
		if (isGame(ref.owner()) && addedAnonymous(ref.owner()) != null) return false;
		return ref.owner().startsWith(vocabulary.platform()) || isAdded(ref);
	}

	boolean isBelow(String type, String above) {
		return isBelow(type, above, new HashSet<>());
	}

	private boolean isBelow(String type, String above, Set<String> seen) {
		if (type.equals(above)) return true;
		if (!seen.add(type)) return false;
		List<String> supertypes = after.supertypes(type);
		return supertypes != null && supertypes.stream().anyMatch(one -> isBelow(one, above, seen));
	}

	/** Whether an object of the class can be changed by calling it: a collection, or a holder of one value. */
	boolean isMutable(String type) {
		return type.startsWith("it/unimi/dsi/fastutil/") || type.startsWith("com/google/common/collect/")
				|| type.startsWith("java/util/concurrent/atomic/") || isBelow(type, "java/util/Collection")
				|| isBelow(type, "java/util/Map") || isBelow(type, "java/lang/ThreadLocal");
	}

	/**
	 * The fields whose collection a method of the platform's, or one it adds to the game, returns as it is, each as
	 * {@code owner.name:desc}: what a caller changes in that, it changes in the field.
	 */
	Set<String> handedOut(MethodInsnNode call) {
		Type returned = Type.getReturnType(call.desc);
		if (returned.getSort() != Type.OBJECT || !isMutable(returned.getInternalName())) return Set.of();
		Ref ref = new Ref(call.getOpcode(), call.owner, call.name, call.desc);
		String declarer = declarer(ref);
		if (declarer == null || vocabulary.isBus(declarer)
				|| !declarer.startsWith(vocabulary.platform()) && !isAdded(new Ref(ref.opcode(), declarer, ref.name(), ref.desc()))) {
			return Set.of();
		}
		MethodNode method = method(declarer, ref.name(), ref.desc());
		if (method == null) return Set.of();
		return handedOut.computeIfAbsent(declarer + "." + ref.name() + ref.desc(), key -> Mutations.returned(declarer, method, this::isMutable));
	}

	/**
	 * The classes of the game and the platform that have their own of a method the patches add, below one of those an
	 * interface is put on: a mod's subclass of one behaves as it does.
	 */
	Set<String> overriders(String method, List<String> targets) {
		if (overriding == null) {
			overriding = new HashMap<>();
			for (String path : Stream.concat(patched.keySet().stream(), platform.keySet().stream()).toList()) {
				if (!path.endsWith(".class")) continue;
				String name = path.substring(0, path.length() - 6);
				ClassIndex.ClassInfo info = after.get(name);
				if (info == null || NestedClasses.isNumbered(name)) continue;
				info.methods().forEach((signature, access) -> {
					if ((access & (Opcodes.ACC_STATIC | Opcodes.ACC_PRIVATE | Opcodes.ACC_SYNTHETIC | Opcodes.ACC_ABSTRACT)) == 0
							&& !signature.startsWith("<") && !vanillaHasMethod(name, signature)) {
						overriding.computeIfAbsent(signature, key -> new TreeSet<>()).add(name);
					}
				});
			}
		}
		Set<String> below = new TreeSet<>();
		for (String type : overriding.getOrDefault(method, Set.of())) {
			if (!targets.contains(type) && targets.stream().anyMatch(target -> isBelow(type, target))) below.add(type);
		}
		return below;
	}

	/** The vanilla classes the patches put an extension type on; empty for any other class. */
	Set<String> extensionTargets(String type) {
		return extensions.getOrDefault(type, Set.of());
	}

	/** The platform's class that the patches give a game class for a superclass; null where they give none. */
	String givenSuperclass(String type) {
		return superclasses.get(type);
	}

	private void findExtensions() {
		boolean unnamed = vocabulary.does(Vocabulary.Habit.UNNAMED_EXTENSIONS);
		for (Map.Entry<String, byte[]> entry : patched.entrySet()) {
			String path = entry.getKey();
			if (!path.endsWith(".class") || !vanilla.containsKey(path)) continue;
			String type = path.substring(0, path.length() - 6);
			ClassReader before = new ClassReader(vanilla.get(path));
			ClassReader after = new ClassReader(entry.getValue());
			List<String> had = List.of(before.getInterfaces());
			for (String added : after.getInterfaces()) {
				if (added.startsWith(vocabulary.platform()) && !had.contains(added)) extend(added, type, unnamed);
			}
			String above = after.getSuperName();
			if (above != null && above.startsWith(vocabulary.platform()) && !above.equals(before.getSuperName())) {
				superclasses.put(type, above);
				if (unnamed) extend(above, type, true);
			}
		}
	}

	/** A type and those above it, where they are named as extensions or need no such name. */
	private void extend(String type, String target, boolean unnamed) {
		Deque<String> queue = new ArrayDeque<>(List.of(type));
		Set<String> seen = new LinkedHashSet<>();
		while (!queue.isEmpty()) {
			String name = queue.poll();
			if (!name.startsWith(vocabulary.platform()) || !seen.add(name)) continue;
			if (unnamed || name.endsWith(EXTENSION)) extensions.computeIfAbsent(name, ignored -> new TreeSet<>()).add(target);
			ClassIndex.ClassInfo info = after.get(name);
			if (info == null) continue;
			queue.addAll(info.interfaces());
			if (unnamed && info.superName() != null) queue.add(info.superName());
		}
	}
}
