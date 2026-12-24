package io.github.cmdralph.fabricatedfml.tools.seams;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.BiPredicate;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

/**
 * Which listed methods need which to work: one that calls a method only the other's recipe adds, that reads state the
 * other writes, that takes a value out of a game field the other no longer reads there, or that gets at
 * {@link OtherContents other contents} of a game field the other uses. State is a field the patches add to a game class, or
 * one of the platform's that changes while the game runs, touched by the method itself or by what it calls close by. A read
 * and a write through the same method are no dependency: such a method, a cache or a switch, serves each caller by itself.
 */
final class Needs {
	/** How many calls away from a listed method its state is still looked for. */
	private static final int DEPTH = 2;

	/**
	 * A method that touches a field, on behalf of a listed one.
	 *
	 * @param initial whether it is a constructor or an initialiser, which only gives the field its first value
	 * @param blank   whether that value says nothing: one the code writes out, or a new empty object
	 * @param toggles whether it sets a flag more than once: on for a while, and off again
	 */
	private record Access(Listing.Method part, String through, boolean initial, boolean blank, boolean toggles) {
	}

	/** Who reads and who writes one field. */
	private static final class State {
		private final List<Access> reads = new ArrayList<>();
		private final List<Access> writes = new ArrayList<>();
	}

	/** A field by the class that declares it. */
	private record Field(String owner, String name, String desc) implements Comparable<Field> {
		@Override
		public int compareTo(Field other) {
			int order = owner.compareTo(other.owner);
			if (order == 0) order = name.compareTo(other.name);
			return order != 0 ? order : desc.compareTo(other.desc);
		}
	}

	private final Game game;
	private final Facts facts;
	private final Map<String, Listing.Method> listed = new HashMap<>();
	private final Map<Field, State> states = new TreeMap<>();
	private final Map<Listing.Method, Set<Listing.Method>> calls = new TreeMap<>();
	/** By a field of the game's own, the hooks that no longer put a value in it, and those that no longer read it. */
	private final Map<String, Set<Listing.Method>> emptied = new TreeMap<>();
	private final Map<String, Set<Listing.Method>> left = new TreeMap<>();
	/** By a field of the game's, the added methods that only put a value in the platform's of the same name. */
	private final Map<String, Set<Listing.Method>> replaced = new TreeMap<>();
	private final OtherContents otherContents;

	Needs(Game game, Facts facts, Listing listing) {
		this.game = game;
		this.facts = facts;
		this.otherContents = new OtherContents(game, this::isFollowed);
		listing.methods().forEach(method -> listed.put(method.at(), method));
	}

	/** Reads what a listed method calls and touches. */
	void add(Listing.Method part, ClassNode owner, MethodNode method) {
		if (part.kind() == Listing.Kind.CHANGED) {
			GameFields.Moved moved = GameFields.of(game, owner, method);
			moved.emptied().forEach(field -> emptied.computeIfAbsent(field, key -> new TreeSet<>()).add(part));
			moved.left().forEach(field -> left.computeIfAbsent(field, key -> new TreeSet<>()).add(part));
			otherContents.add(part, owner, method);
		}
		Deque<Body> queue = new ArrayDeque<>(List.of(new Body(owner, method, part.at())));
		Set<String> entered = new HashSet<>(List.of(part.at()));
		for (int depth = 0; depth <= DEPTH && !queue.isEmpty(); depth++) {
			Deque<Body> next = new ArrayDeque<>();
			for (Body body : queue) read(part, body, depth < DEPTH ? next : null, entered);
			queue = next;
		}
	}

	/** A method to read, with the name its accesses go by. */
	private record Body(ClassNode owner, MethodNode method, String through) {
	}

	private void read(Listing.Method part, Body body, Deque<Body> next, Set<String> entered) {
		Set<Ref> refs = Refs.of(body.owner(), body.method(), game::addedAnonymous);
		Set<String> changed = new HashSet<>();
		for (Refs.Body one : Refs.bodies(body.owner(), body.method(), game::addedAnonymous)) {
			// Not what it changes through a getter: that is mostly another object's, whose readers it does nothing for.
			changed.addAll(Mutations.own(one.owner().name, one.method(), game, facts::isEvent));
		}
		Set<String> made = made(body.method());
		for (Ref ref : refs) {
			if (ref.isMethod()) {
				call(part, ref, next, entered);
			} else {
				touch(part, ref, body, changed.contains(ref.toString()), made);
			}
		}
	}

	/** The classes a method makes new objects of: what it does to their fields stays with them. */
	private static Set<String> made(MethodNode method) {
		Set<String> made = new HashSet<>();
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof TypeInsnNode type && type.getOpcode() == Opcodes.NEW) made.add(type.desc);
		}
		return made;
	}

	private void call(Listing.Method part, Ref ref, Deque<Body> next, Set<String> entered) {
		String declarer = game.declarer(ref);
		if (declarer == null) return;
		Listing.Method called = listed.get(declarer + "#" + ref.name() + ref.desc());
		// One the game has needs no recipe to be there.
		if (called != null && called.kind() != Listing.Kind.CHANGED && !called.equals(part)) {
			calls.computeIfAbsent(part, key -> new TreeSet<>()).add(called);
		}
		if (next == null || called != null || !isFollowed(declarer, ref)) return;
		MethodNode method = game.method(declarer, ref.name(), ref.desc());
		String key = declarer + "." + ref.name() + ref.desc();
		if (method != null && entered.add(key)) next.add(new Body(game.node(declarer), method, key));
	}

	/** Into the platform and what the patches add to the game, but not the bus, events or what only holds a value. */
	private boolean isFollowed(String declarer, Ref ref) {
		if (!declarer.startsWith(game.vocabulary.platform())) return game.isAdded(new Ref(ref.opcode(), declarer, ref.name(), ref.desc()));
		return !game.vocabulary.isBus(declarer) && !facts.isEvent(declarer) && !facts.isHolder(declarer);
	}

	private void touch(Listing.Method part, Ref ref, Body body, boolean changed, Set<String> made) {
		String declarer = game.declarer(ref);
		if (declarer == null) return;
		boolean isStatic = ref.opcode() == Opcodes.GETSTATIC || ref.opcode() == Opcodes.PUTSTATIC;
		boolean write = ref.opcode() == Opcodes.PUTFIELD || ref.opcode() == Opcodes.PUTSTATIC;
		if (declarer.startsWith(game.vocabulary.platform())) {
			if (!isShared(declarer, ref, isStatic)) return;
			// A constructor sets up its own object.
			if (!isStatic && (made.contains(declarer) || body.method().name.equals("<init>") && declarer.equals(body.owner().name))) return;
		} else if (!game.isAdded(ref)) {
			return;
		}
		State state = states.computeIfAbsent(new Field(declarer, ref.name(), ref.desc()), key -> new State());
		boolean initial = body.method().name.startsWith("<");
		boolean blank = initial && write && GameFields.writesBlank(body.owner(), body.method(), ref);
		Access access = new Access(part, body.through(), initial, blank, write && toggles(body.method(), ref));
		if (write) {
			state.writes.add(access);
			ClassNode before = game.vanillaNode(declarer);
			if (before != null && part.kind() == Listing.Kind.ADDED && body.through().equals(part.at())) {
				before.fields.stream().filter(field -> field.name.equals(ref.name()))
						.forEach(field -> replaced.computeIfAbsent(declarer + "." + field.name + ":" + field.desc, key -> new TreeSet<>()).add(part));
			}
		} else {
			state.reads.add(access);
			// What is put into a collection changes what the next reader finds.
			if (changed) state.writes.add(access);
		}
	}

	private static boolean toggles(MethodNode method, Ref ref) {
		if (!ref.desc().equals("Z")) return false;
		int sets = 0;
		for (AbstractInsnNode insn : method.instructions) {
			if (insn instanceof FieldInsnNode field && field.getOpcode() == ref.opcode() && field.owner.equals(ref.owner())
					&& field.name.equals(ref.name())) {
				sets++;
			}
		}
		return sets > 1;
	}

	/** Whether a field of the platform's holds something that changes as the game runs, and that hooks could pass on. */
	private boolean isShared(String declarer, Ref ref, boolean isStatic) {
		if (game.vocabulary.isBus(declarer) || facts.isEvent(declarer) || facts.isHolder(declarer) || facts.isConfig(declarer)) {
			return false;
		}
		if (ref.desc().startsWith("L" + game.vocabulary.bus()) || ref.desc().equals("Lorg/slf4j/Logger;")
				|| ref.desc().startsWith("Lorg/apache/logging/")) {
			return false;
		}
		FieldNode field = game.field(declarer, ref.name(), ref.desc());
		if (field == null) return false;
		// A constant: it is the same whoever reads it.
		return !isStatic || (field.access & Opcodes.ACC_FINAL) == 0 || !ref.desc().equals("Ljava/lang/String;") && ref.desc().length() > 1;
	}

	/** The listed methods each needs for a method it calls to be there. */
	Map<Listing.Method, Set<Listing.Method>> calls() {
		return calls;
	}

	/**
	 * The listed methods each needs, for a call or for state. Who reads needs who writes; who turns a flag on for a while
	 * also needs who reads it, since it counts on them to act otherwise meanwhile.
	 */
	Map<Listing.Method, Set<Listing.Method>> all() {
		Map<Listing.Method, Set<Listing.Method>> all = new TreeMap<>();
		calls.forEach((part, called) -> all.put(part, new TreeSet<>(called)));
		states.forEach((field, state) -> {
			if (isCounter(field, state)) return;
			for (Access read : state.reads) {
				for (Access write : state.writes) {
					if (read.part().equals(write.part()) || read.through().equals(write.through())) continue;
					all.computeIfAbsent(read.part(), key -> new TreeSet<>()).add(write.part());
					if (write.toggles()) all.computeIfAbsent(write.part(), key -> new TreeSet<>()).add(read.part());
				}
			}
		});
		return all;
	}

	/**
	 * What has to be loaded with each listed method: what {@link #all} says, and every hook of each group it relies on, as
	 * which of them runs isn't known. Unlike {@link #all}, that follows what an added method writes back to the hooks that
	 * call it, which without it give an added field no value.
	 *
	 * @param groups as {@link #groups} gives them
	 */
	Map<Listing.Method, Set<Listing.Method>> together(Map<Listing.Method, Set<Listing.Method>> all, Map<String, List<List<String>>> groups) {
		Map<Listing.Method, Set<Listing.Method>> together = new TreeMap<>();
		all.forEach((part, some) -> together.put(part, new TreeSet<>(some)));
		acting().forEach((part, readers) -> together.computeIfAbsent(part, key -> new TreeSet<>()).addAll(readers));
		groups.forEach((hook, some) -> {
			Set<Listing.Method> with = together.computeIfAbsent(listed.get(hook), key -> new TreeSet<>());
			some.forEach(group -> group.forEach(member -> with.add(listed.get(member))));
		});
		return together;
	}

	/**
	 * What each hook relies on, for when one is left out of a launch or loaded by itself: groups of methods, of each of which
	 * one has to be there. A method the platform adds that isn't always there, as only listed ones call it, is a group of its
	 * own for each hook that runs it. So is, for a hook that no longer puts a value in a field of the game's, each hook that
	 * no longer reads it there: the game's version of that one would find nothing. Who gets at {@link OtherContents} of a field
	 * of the game's relies on each hook that uses the field itself. The same goes for an added method that puts
	 * a value in a field the platform has in the place of the game's; it is the only kind of added method that can be left out
	 * as well, so it is a group for those that run it too. The other groups are for state, of hooks only. Who reads a field
	 * needs one of those that write it, but each writer that is required or a constructor of the field's class by itself, as
	 * what it makes would lack the value; who turns a flag on for a while also needs one of those that read it. What an added
	 * method reads and writes counts for the hooks that call it, and for no one else.
	 *
	 * @param owned the added methods that are only loaded with what calls them
	 * @return by hook, as {@code class#name(args)ret}, its groups; all sorted
	 */
	Map<String, List<List<String>>> groups(Set<Listing.Method> owned) {
		Map<Listing.Method, Set<Listing.Method>> runBy = runBy();
		Map<String, Set<List<String>>> groups = new TreeMap<>();
		owned.forEach(part -> runBy.getOrDefault(part, Set.of()).forEach(hook -> rely(groups, hook, List.of(part))));
		emptied.forEach((field, hooks) -> hooks.forEach(hook -> left.getOrDefault(field, Set.of()).stream()
				.filter(reader -> !reader.equals(hook)).forEach(reader -> rely(groups, hook, List.of(reader)))));
		otherContents.needs((hook, user) -> rely(groups, hook, List.of(user)));
		replaced.forEach((field, some) -> some.forEach(method -> {
			left.getOrDefault(field, Set.of()).forEach(reader -> rely(groups, method, List.of(reader)));
			runBy.getOrDefault(method, Set.of()).forEach(hook -> rely(groups, hook, List.of(method)));
		}));
		states.forEach((field, state) -> {
			if (isCounter(field, state)) return;
			Map<Listing.Method, Set<String>> readers = byHook(state.reads, runBy, (access, hook) -> true);
			boolean isStatic = (game.field(field.owner(), field.name(), field.desc()).access & Opcodes.ACC_STATIC) != 0;
			Predicate<Listing.Method> constructor = method -> !isStatic && method.owner().equals(field.owner())
					&& method.method().startsWith("<init>");
			// Where a constructor of the class sets the field, what is made without a hook that makes such objects has its
			// value from there. Where none does, that hook is the only one to set it.
			BiPredicate<Access, Listing.Method> notOfAMadeObject = (access, hook) -> !isOfAMadeObject(field, access.part(), hook);
			boolean filled = byHook(state.writes, runBy, notOfAMadeObject).keySet().stream().anyMatch(constructor);
			BiPredicate<Access, Listing.Method> forOthers = filled ? notOfAMadeObject : (access, hook) -> true;
			Map<Listing.Method, Set<String>> writers = byHook(state.writes, runBy, forOthers);
			Map<Listing.Method, Set<String>> togglers = byHook(state.writes.stream().filter(Access::toggles).toList(), runBy, forOthers);
			// Who gives the value to what it makes: an object made by one of these would lack it. Not all the build requires
			// are among them: a constructor of the game's may only hand on to an added one.
			Predicate<Listing.Method> fills = writer -> writer.required() || constructor.test(writer);
			readers.forEach((reader, through) -> {
				List<Listing.Method> others = others(writers, reader, through);
				others.stream().filter(fills).forEach(writer -> rely(groups, reader, List.of(writer)));
				rely(groups, reader, others.stream().filter(fills.negate()).toList());
			});
			togglers.forEach((toggler, through) -> rely(groups, toggler, others(readers, toggler, through)));
		});
		Map<String, List<List<String>>> sorted = new TreeMap<>();
		groups.forEach((hook, some) -> sorted.put(hook, some.stream().sorted(Comparator.comparing(group -> String.join(" ", group))).toList()));
		return sorted;
	}

	/** By hook, those that read what it puts into state: what it stores does nothing without them. */
	Map<Listing.Method, Set<Listing.Method>> acting() {
		Map<Listing.Method, Set<Listing.Method>> runBy = runBy();
		Map<Listing.Method, Set<Listing.Method>> acting = new TreeMap<>();
		states.forEach((field, state) -> {
			if (isCounter(field, state)) return;
			Map<Listing.Method, Set<String>> readers = byHook(state.reads, runBy, (access, hook) -> true);
			byHook(state.writes.stream().filter(write -> !write.blank()).toList(), runBy, (access, hook) -> true)
					.forEach((writer, through) -> acting.computeIfAbsent(writer, key -> new TreeSet<>()).addAll(others(readers, writer, through)));
		});
		return acting;
	}

	/** By field, as {@code class.name:desc}, the hooks that read it, each with the methods it does so through. */
	Map<String, Map<Listing.Method, Set<String>>> readByHook() {
		Map<Listing.Method, Set<Listing.Method>> runBy = runBy();
		Map<String, Map<Listing.Method, Set<String>>> read = new TreeMap<>();
		states.forEach((field, state) -> {
			if (isCounter(field, state) || state.reads.isEmpty()) return;
			read.put(field.owner() + "." + field.name() + ":" + field.desc(), byHook(state.reads, runBy, (access, hook) -> true));
		});
		return read;
	}

	/** By listed method, the hooks that run it: a hook itself, and those that call an added method, also through others. */
	private Map<Listing.Method, Set<Listing.Method>> runBy() {
		Map<Listing.Method, Set<Listing.Method>> runBy = new HashMap<>();
		for (Listing.Method hook : listed.values()) {
			if (hook.kind() == Listing.Kind.ADDED) continue;
			Deque<Listing.Method> queue = new ArrayDeque<>(List.of(hook));
			while (!queue.isEmpty()) {
				Listing.Method part = queue.poll();
				if (!runBy.computeIfAbsent(part, key -> new TreeSet<>()).add(hook)) continue;
				calls.getOrDefault(part, Set.of()).stream().filter(called -> called.kind() == Listing.Kind.ADDED).forEach(queue::add);
			}
		}
		return runBy;
	}

	/**
	 * Whether an added constructor's write is to an object a hook makes with it, not one of its own class that hands on to
	 * it. The objects made without that hook have their values from the game's constructors.
	 */
	private static boolean isOfAMadeObject(Field field, Listing.Method part, Listing.Method hook) {
		return part.kind() == Listing.Kind.ADDED && part.method().startsWith("<init>") && part.owner().equals(field.owner())
				&& !(hook.method().startsWith("<init>") && hook.owner().equals(part.owner()));
	}

	/**
	 * By hook, the methods through which it gets at the field.
	 *
	 * @param counts whether an access counts for a hook that runs it
	 */
	private static Map<Listing.Method, Set<String>> byHook(List<Access> accesses, Map<Listing.Method, Set<Listing.Method>> runBy,
			BiPredicate<Access, Listing.Method> counts) {
		Map<Listing.Method, Set<String>> byHook = new TreeMap<>();
		for (Access access : accesses) {
			for (Listing.Method hook : runBy.getOrDefault(access.part(), Set.of())) {
				if (counts.test(access, hook)) byHook.computeIfAbsent(hook, key -> new HashSet<>()).add(access.through());
			}
		}
		return byHook;
	}

	/** The other hooks that don't get at the field through the one method this one does, which would serve each by itself. */
	private static List<Listing.Method> others(Map<Listing.Method, Set<String>> hooks, Listing.Method hook, Set<String> through) {
		return hooks.entrySet().stream()
				.filter(other -> !other.getKey().equals(hook))
				.filter(other -> through.size() != 1 || !other.getValue().equals(through))
				.map(Map.Entry::getKey)
				.toList();
	}

	private static void rely(Map<String, Set<List<String>>> groups, Listing.Method hook, List<Listing.Method> group) {
		if (group.isEmpty()) return;
		groups.computeIfAbsent(hook.at(), key -> new HashSet<>()).add(group.stream().map(Listing.Method::at).toList());
	}

	/**
	 * Whether a field is a number that is only ever counted up and down, such as how deep a recursion is: each method that
	 * changes it puts it back, so no method waits for another.
	 */
	private static boolean isCounter(Field field, State state) {
		if (!field.desc().equals("I")) return false;
		Set<String> readers = state.reads.stream().map(Access::through).collect(Collectors.toSet());
		return state.writes.stream().allMatch(write -> write.initial() || readers.contains(write.through()));
	}

	/**
	 * What a mod reads the platform's state with: the public field, or a public method of its class that reads it. A mod
	 * that does so needs the hooks that write it.
	 */
	Map<Listing.Method, Set<Trigger>> readers(Names names) {
		Map<Listing.Method, Set<Trigger>> readers = new TreeMap<>();
		states.forEach((field, state) -> {
			if (!field.owner().startsWith(game.vocabulary.platform()) || state.writes.isEmpty()) return;
			Set<Trigger> ways = ways(field, names);
			state.writes.forEach(write -> readers.computeIfAbsent(write.part(), key -> new TreeSet<>()).addAll(ways));
		});
		return readers;
	}

	private Set<Trigger> ways(Field field, Names names) {
		Set<Trigger> ways = new TreeSet<>();
		if (!facts.isPublic(field.owner())) return ways;
		String family = names.api(field.owner(), null);
		ClassNode node = game.node(field.owner());
		if ((game.field(field.owner(), field.name(), field.desc()).access & Opcodes.ACC_PUBLIC) != 0) {
			ways.add(Trigger.of(Trigger.Type.STATE, field.owner() + "." + field.name(), family));
		}
		for (MethodNode method : node.methods) {
			if ((method.access & Opcodes.ACC_PUBLIC) == 0 || (method.access & Opcodes.ACC_SYNTHETIC) != 0 || method.name.startsWith("<")) {
				continue;
			}
			for (Ref ref : Refs.of(node, method, game::addedAnonymous)) {
				if ((ref.opcode() == Opcodes.GETSTATIC || ref.opcode() == Opcodes.GETFIELD) && ref.name().equals(field.name())
						&& ref.owner().equals(field.owner())) {
					ways.add(Trigger.of(Trigger.Type.STATE, field.owner() + "." + method.name + method.desc, family));
					break;
				}
			}
		}
		return ways;
	}
}
