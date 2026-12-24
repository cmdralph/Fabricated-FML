package io.github.cmdralph.fabricatedfml.tools.runtime;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Stream;

import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.LookupSwitchInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TableSwitchInsnNode;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassShapes;
import io.github.cmdralph.fabricatedfml.core.json.Json;
import io.github.cmdralph.fabricatedfml.core.patch.ClassRecipes;
import io.github.cmdralph.fabricatedfml.core.patch.GamePatches;
import io.github.cmdralph.fabricatedfml.tools.patches.HookRules;

/**
 * Lists the methods of the game's that lose their last caller to the hooks, with the hooks that took their calls: a mixin
 * into such a method never runs. Only methods count that nothing reaches but by naming them: private and static ones,
 * constructors, and those whose place in a call no other method can take, as none has their name and descriptor in a
 * supertype, in a class below, or in what such a class has above it. One of these that could be overridden, or called by a
 * mod's own class, counts only where the game calls it. A method counts as called where code that can run calls it or hands it
 * on, the game's or the platform's, so one that only uncalled methods call is uncalled too. What runs only while the game is
 * developed, such as its self-tests, is called by neither side.
 *
 * <p>An {@code uncalled} rule of the hooks takes a method off the list, and fails the build where neither side has it.
 *
 * <p>Arguments: the file to write, the rules of the hooks, the Minecraft version, the folders with the recipes of the members and of the hooks, the platform's jars and
 * folders of generated classes separated by commas, the game's patched jar, the client's jar, then the server's.
 */
public final class UncalledMethods {
	/** The flags by which the game does something only while it is developed, 26.x's and 1.20.1's, as {@code owner.name}. */
	private static final Set<String> DEVELOPMENT = Set.of("net/minecraft/SharedConstants.IS_RUNNING_IN_IDE",
			"net/minecraft/util/DevUtil.IS_RUNNING_IN_IDE", "net/minecraft/class_155.field_1125");

	/** A side's methods by {@code class#name(args)ret}, each with those of the game's it calls or hands on. */
	private record Calls(Map<String, Set<String>> from, Map<String, Set<String>> to) {
		static Calls none() {
			return new Calls(new HashMap<>(), new HashMap<>());
		}

		void add(String caller, String callee) {
			from.computeIfAbsent(caller, key -> new TreeSet<>()).add(callee);
			to.computeIfAbsent(callee, key -> new TreeSet<>()).add(caller);
		}

		Set<String> of(String caller) {
			return from.getOrDefault(caller, Set.of());
		}

		Set<String> callers(String callee) {
			return to.getOrDefault(callee, Set.of());
		}

		/** All that runs when these do. */
		Set<String> reachable(Collection<String> roots) {
			Set<String> reached = new HashSet<>();
			Deque<String> waiting = new ArrayDeque<>(roots);
			while (!waiting.isEmpty()) {
				String one = waiting.poll();
				if (reached.add(one)) waiting.addAll(of(one));
			}
			return reached;
		}
	}

	private final GamePatches patches;
	/** Classes that aren't the game's before any hook: as the platform has them, its own, or the JDK's. */
	private final Function<String, ClassNode> platform;
	private final Collection<ClassNode> platformCode;

	/**
	 * @param files    the recipe files by their paths in the runtime library
	 * @param platform a class as the platform has it, or one that neither has, or null
	 * @param code     the platform's own classes, whose calls count
	 */
	UncalledMethods(Map<String, byte[]> files, Function<String, ClassNode> platform, Collection<ClassNode> code) {
		patches = new GamePatches(files.keySet(), files::get, new ClassShapes(Map.of(), Set.of(), Map.of(), Map.of()));
		this.platform = platform;
		platformCode = code;
	}

	public static void main(String[] args) throws IOException {
		Map<String, byte[]> files = new TreeMap<>();
		HookRules rules = HookRules.parse(Files.readString(Path.of(args[1])), args[2]);
		MovedCalls.read(Path.of(args[3]), ClassRecipes.MEMBERS, files);
		MovedCalls.read(Path.of(args[4]), ClassRecipes.HOOKS, files);
		PlatformCode code = PlatformCode.read(args[5], Path.of(args[6]));
		UncalledMethods uncalled = new UncalledMethods(files, code.lookup(), code.own());

		Map<String, Map<String, Set<String>>> sides = new LinkedHashMap<>();
		int jar = 7;
		for (String name : List.of("client", "server")) {
			sides.put(name, uncalled.find(PlatformCode.game(Path.of(args[jar++]))));
		}
		allow(rules.uncalled(), sides.values());

		Map<String, Object> json = new LinkedHashMap<>();
		sides.forEach((name, found) -> {
			Map<String, Object> side = new TreeMap<>();
			found.forEach((method, hooks) -> {
				if (!hooks.isEmpty()) side.put(method, List.copyOf(hooks));
				else System.out.println("Uncalled: no hook takes the calls of " + method + " on the " + name);
			});
			json.put(name, side);
			System.out.println("Uncalled: " + side.size() + " methods on the " + name);
		});
		Files.writeString(Path.of(args[0]), Json.write(json, true));
	}

	/**
	 * Takes the methods the rules allow to lose their callers off each side's list.
	 *
	 * @throws IllegalStateException naming the rules whose method no side lists
	 */
	static void allow(Collection<String> allowed, Collection<Map<String, Set<String>>> sides) {
		List<String> stale = new ArrayList<>();
		for (String method : allowed) {
			boolean isListed = false;
			for (Map<String, Set<String>> side : sides) isListed |= side.remove(method) != null;
			if (!isListed) stale.add("uncalled " + method);
		}
		if (!stale.isEmpty()) throw new IllegalStateException("Rules of the hooks that find nothing: " + stale);
	}

	/**
	 * @param game one side's classes before any change, by name
	 * @return the methods that lose their last caller, as {@code class#name(args)ret}, each with the hooks that took calls on
	 *         the way, in the same form
	 */
	Map<String, Set<String>> find(Map<String, byte[]> game) throws IOException {
		Map<String, ClassNode> before = new TreeMap<>();
		Map<String, ClassNode> after = new TreeMap<>();
		Set<String> hooked = new HashSet<>();
		for (Map.Entry<String, byte[]> entry : game.entrySet()) {
			String type = entry.getKey();
			before.put(type, MovedCalls.node(entry.getValue()));
			byte[] patched = patches.patch(type, entry.getValue(), method -> true).bytes();
			after.put(type, patched == entry.getValue() ? before.get(type) : MovedCalls.node(patched));
			for (String hook : patches.hooks(type)) hooked.add(type + "#" + hook);
		}

		Set<String> candidates = new TreeSet<>();
		Set<String> roots = new HashSet<>();
		// Those that could be overridden and that the game calls: they run for it, and afterwards only where something still does.
		Set<String> overridable = new HashSet<>();
		Set<String> added = new HashSet<>();
		Calls had = calls(before, before::get);
		Families families = new Families(before, after);
		for (ClassNode type : before.values()) {
			for (MethodNode method : type.methods) {
				String key = type.name + "#" + method.name + method.desc;
				if (!families.isNamedOnly(type, method)) {
					roots.add(key);
				} else if (!isOverridable(type, method)) {
					candidates.add(key);
				} else {
					roots.add(key);
					overridable.add(key);
				}
			}
		}
		Set<String> ran = had.reachable(roots);
		// One that nothing calls which runs is there for others to call, whatever the hooks do.
		overridable.removeIf(key -> had.callers(key).stream().noneMatch(ran::contains));
		candidates.addAll(overridable);
		// What the platform adds runs for it and for mods unless it is private.
		for (ClassNode type : after.values()) {
			ClassNode old = before.get(type.name);
			for (MethodNode method : type.methods) {
				if ((method.access & Opcodes.ACC_PRIVATE) == 0 && declared(old, method.name + method.desc) == null) {
					added.add(type.name + "#" + method.name + method.desc);
				}
			}
		}
		Function<String, ClassNode> lookup = name -> after.containsKey(name) ? after.get(name) : platform.apply(name);
		Calls has = calls(after, lookup);
		Set<String> entries = new HashSet<>(added);
		entries.addAll(roots);
		entries.removeAll(overridable);
		for (ClassNode type : platformCode) {
			for (MethodNode method : type.methods) callees(method, after, lookup, entries::add);
		}

		// Lambdas and their like, which have no hook of their own: their code goes with that of the methods that make them.
		Set<String> synthetic = new HashSet<>();
		for (ClassNode type : after.values()) {
			for (MethodNode method : type.methods) {
				if ((method.access & (Opcodes.ACC_SYNTHETIC | Opcodes.ACC_BRIDGE)) == Opcodes.ACC_SYNTHETIC) {
					synthetic.add(type.name + "#" + method.name + method.desc);
				}
			}
		}

		Set<String> runs = has.reachable(entries);
		Map<String, Set<String>> uncalled = new TreeMap<>();
		for (String method : candidates) {
			if (ran.contains(method) && !runs.contains(method)) uncalled.put(method, takers(method, had, has, ran, runs, hooked, synthetic));
		}
		return uncalled;
	}

	/** The hooks without which something that runs would still call this method. */
	private static Set<String> takers(String method, Calls had, Calls has, Set<String> ran, Set<String> runs, Set<String> hooked,
			Set<String> synthetic) {
		Set<String> takers = new TreeSet<>();
		Set<String> seen = new HashSet<>();
		Deque<String> waiting = new ArrayDeque<>(List.of(method));
		while (!waiting.isEmpty()) {
			String callee = waiting.poll();
			if (!seen.add(callee)) continue;
			for (String caller : had.callers(callee)) {
				if (!ran.contains(caller)) continue;
				// A caller that runs no more lost its own calls on the way.
				if (!runs.contains(caller)) waiting.add(caller);
				if (has.of(caller).contains(callee)) continue;
				if (hooked.contains(caller)) takers.add(caller);
				else if (runs.contains(caller)) takers.addAll(makers(caller, has, hooked, synthetic));
			}
		}
		return takers;
	}

	/** The hooks a synthetic method belongs to, such as the one that makes a lambda. */
	private static Set<String> makers(String part, Calls has, Set<String> hooked, Set<String> synthetic) {
		Set<String> makers = new TreeSet<>();
		Set<String> seen = new HashSet<>();
		Deque<String> waiting = new ArrayDeque<>(List.of(part));
		while (!waiting.isEmpty()) {
			String one = waiting.poll();
			if (!seen.add(one)) continue;
			if (hooked.contains(one)) makers.add(one);
			else if (synthetic.contains(one)) waiting.addAll(has.callers(one));
		}
		return makers;
	}

	/** Whether another class could override a method. */
	private static boolean isOverridable(ClassNode type, MethodNode method) {
		return (method.access & (Opcodes.ACC_STATIC | Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL)) == 0 && (type.access & Opcodes.ACC_FINAL) == 0
				&& !method.name.equals("<init>");
	}

	/** What is above and below the game's classes, before and after the hooks and in the platform's own code. */
	private final class Families {
		private final Map<String, ClassNode> before;
		private final Map<String, ClassNode> after;
		private final Map<String, Set<String>> below = new HashMap<>();
		/** By class, what {@link #others} found. */
		private final Map<String, Set<String>> others = new HashMap<>();

		Families(Map<String, ClassNode> before, Map<String, ClassNode> after) {
			this.before = before;
			this.after = after;
			Stream.of(before.values(), after.values(), platformCode).flatMap(Collection::stream).forEach(node -> {
				for (String supertype : supertypes(node)) below.computeIfAbsent(supertype, key -> new HashSet<>()).add(node.name);
			});
		}

		/** Whether nothing reaches a method but code that names it: no other class's method can take its place in a call. */
		boolean isNamedOnly(ClassNode type, MethodNode method) {
			if ((method.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0 || method.name.equals("<clinit>")) return false;
			boolean isStatic = (method.access & Opcodes.ACC_STATIC) != 0;
			// The launcher and reflection call these.
			if (isStatic && (method.name.equals("main") && method.desc.equals("([Ljava/lang/String;)V")
					|| (type.access & Opcodes.ACC_ENUM) != 0 && (method.name.equals("values") || method.name.equals("valueOf")))) {
				return false;
			}
			if (isStatic || (method.access & Opcodes.ACC_PRIVATE) != 0 || method.name.equals("<init>")) return true;
			if (!others.containsKey(type.name)) others.put(type.name, others(type.name));
			Set<String> taken = others.get(type.name);
			return taken != null && !taken.contains(method.name + method.desc);
		}

		/**
		 * The {@code name(args)ret} of the methods that can take the place of one of a class's in a call: those of its
		 * supertypes, of the classes below it, and of what else those have above them, such as an interface that such a class
		 * fulfils with a method of this one. Null where one of these can't be read, which may declare any.
		 */
		private Set<String> others(String type) {
			Deque<String> waiting = new ArrayDeque<>(List.of(type));
			Set<String> family = new HashSet<>();
			while (!waiting.isEmpty()) {
				String name = waiting.poll();
				if (family.add(name)) waiting.addAll(below.getOrDefault(name, Set.of()));
			}
			waiting.addAll(family);
			Set<String> seen = new HashSet<>();
			Set<String> declared = new HashSet<>();
			while (!waiting.isEmpty()) {
				String name = waiting.poll();
				if (!seen.add(name)) continue;
				// The patched game's form has the interfaces that no recipe gives a class.
				List<ClassNode> forms = Stream.of(before.get(name), after.get(name), platform.apply(name)).filter(Objects::nonNull).toList();
				if (forms.isEmpty()) return null;
				for (ClassNode node : forms) {
					waiting.addAll(supertypes(node));
					if (name.equals(type)) continue;
					for (MethodNode method : node.methods) {
						if ((method.access & (Opcodes.ACC_STATIC | Opcodes.ACC_PRIVATE)) == 0) declared.add(method.name + method.desc);
					}
				}
			}
			return declared;
		}
	}

	private static List<String> supertypes(ClassNode node) {
		List<String> supertypes = new ArrayList<>(node.interfaces);
		if (node.superName != null) supertypes.add(node.superName);
		return supertypes;
	}

	private static MethodNode declared(ClassNode node, String key) {
		if (node == null) return null;
		for (MethodNode method : node.methods) {
			if (key.startsWith(method.name) && key.equals(method.name + method.desc)) return method;
		}
		return null;
	}

	private static Calls calls(Map<String, ClassNode> classes, Function<String, ClassNode> lookup) {
		Calls calls = Calls.none();
		for (ClassNode type : classes.values()) {
			for (MethodNode method : type.methods) {
				String caller = type.name + "#" + method.name + method.desc;
				callees(method, classes, lookup, callee -> {
					if (!callee.equals(caller)) calls.add(caller, callee);
				});
			}
		}
		return calls;
	}

	/** The methods of the game's that a method calls or hands on, by the class that declares each. */
	private static void callees(MethodNode method, Map<String, ClassNode> game, Function<String, ClassNode> lookup,
			Consumer<String> callees) {
		for (AbstractInsnNode insn : played(method)) {
			if (insn instanceof MethodInsnNode call) {
				callee(call.owner, call.name + call.desc, game, lookup, callees);
			} else if (insn instanceof InvokeDynamicInsnNode dynamic) {
				for (Object argument : dynamic.bsmArgs) {
					if (argument instanceof Handle handle) callee(handle, game, lookup, callees);
				}
			} else if (insn instanceof LdcInsnNode constant && constant.cst instanceof Handle handle) {
				callee(handle, game, lookup, callees);
			}
		}
	}

	/**
	 * The instructions of a method that a player's game may run: not those straight behind the check of a development flag, up
	 * to the first place that a jump leads to.
	 */
	private static List<AbstractInsnNode> played(MethodNode method) {
		Set<LabelNode> entered = new HashSet<>();
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof JumpInsnNode jump) entered.add(jump.label);
			if (insn instanceof TableSwitchInsnNode table) {
				entered.add(table.dflt);
				entered.addAll(table.labels);
			}
			if (insn instanceof LookupSwitchInsnNode lookup) {
				entered.add(lookup.dflt);
				entered.addAll(lookup.labels);
			}
		}
		method.tryCatchBlocks.forEach(block -> entered.add(block.handler));
		List<AbstractInsnNode> played = new ArrayList<>();
		for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null; insn = insn.getNext()) {
			played.add(insn);
			if (insn.getOpcode() == Opcodes.IFEQ && insn.getPrevious() instanceof FieldInsnNode flag
					&& DEVELOPMENT.contains(flag.owner + "." + flag.name)) {
				while (insn.getNext() != null && !entered.contains(insn.getNext())) insn = insn.getNext();
			}
		}
		return played;
	}

	private static void callee(Handle handle, Map<String, ClassNode> game, Function<String, ClassNode> lookup,
			Consumer<String> callees) {
		if (handle.getDesc().startsWith("(")) callee(handle.getOwner(), handle.getName() + handle.getDesc(), game, lookup, callees);
	}

	private static void callee(String owner, String key, Map<String, ClassNode> game, Function<String, ClassNode> lookup,
			Consumer<String> callees) {
		Deque<String> waiting = new ArrayDeque<>(List.of(owner));
		Set<String> seen = new HashSet<>();
		while (!waiting.isEmpty()) {
			String name = waiting.poll();
			if (name.startsWith("[") || !seen.add(name)) continue;
			ClassNode node = lookup.apply(name);
			if (node == null) continue;
			if (declared(node, key) != null) {
				if (game.containsKey(name)) callees.accept(name + "#" + key);
				return;
			}
			waiting.addAll(supertypes(node));
		}
	}
}
