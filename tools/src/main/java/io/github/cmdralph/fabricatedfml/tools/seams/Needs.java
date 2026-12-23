package io.github.cmdralph.fabricatedfml.tools.seams;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

/**
 * Which listed methods need which to work: one that calls a method only the other's recipe adds, or that reads state the
 * other writes. State is a field the patches add to a game class, or one of the platform's that changes while the game
 * runs, touched by the method itself or by what it calls close by. A read and a write through the same method are no
 * dependency: such a method, a cache or a switch, serves each caller by itself.
 */
final class Needs {
	/** How many calls away from a listed method its state is still looked for. */
	private static final int DEPTH = 2;
	/**
	 * A method that touches a field, on behalf of a listed one.
	 *
	 * @param initial whether it is a constructor or an initialiser, which only gives the field its first value
	 * @param toggles whether it sets a flag more than once: on for a while, and off again
	 */
	private record Access(Listing.Method part, String through, boolean initial, boolean toggles) {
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

	Needs(Game game, Facts facts, Listing listing) {
		this.game = game;
		this.facts = facts;
		listing.methods().forEach(method -> listed.put(method.at(), method));
	}

	/** Reads what a listed method calls and touches. */
	void add(Listing.Method part, ClassNode owner, MethodNode method) {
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
			changed.addAll(Mutations.of(one.owner().name, one.method(), game::isMutable, facts::isEvent));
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
		if (!declarer.startsWith(Game.PLATFORM)) return game.isAdded(new Ref(ref.opcode(), declarer, ref.name(), ref.desc()));
		return !declarer.startsWith("net/neoforged/bus/") && !facts.isEvent(declarer) && !facts.isHolder(declarer);
	}

	private void touch(Listing.Method part, Ref ref, Body body, boolean changed, Set<String> made) {
		String declarer = game.declarer(ref);
		if (declarer == null) return;
		boolean isStatic = ref.opcode() == Opcodes.GETSTATIC || ref.opcode() == Opcodes.PUTSTATIC;
		boolean write = ref.opcode() == Opcodes.PUTFIELD || ref.opcode() == Opcodes.PUTSTATIC;
		if (declarer.startsWith(Game.PLATFORM)) {
			if (!isShared(declarer, ref, isStatic)) return;
			// A constructor sets up its own object.
			if (!isStatic && (made.contains(declarer) || body.method().name.equals("<init>") && declarer.equals(body.owner().name))) return;
		} else if (!game.isAdded(ref)) {
			return;
		}
		State state = states.computeIfAbsent(new Field(declarer, ref.name(), ref.desc()), key -> new State());
		Access access = new Access(part, body.through(), body.method().name.startsWith("<"), write && toggles(body.method(), ref));
		if (write) {
			state.writes.add(access);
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
		if (declarer.startsWith("net/neoforged/bus/") || facts.isEvent(declarer) || facts.isHolder(declarer) || facts.isConfig(declarer)) {
			return false;
		}
		if (ref.desc().startsWith("Lnet/neoforged/bus/") || ref.desc().equals("Lorg/slf4j/Logger;")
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
			if (!field.owner().startsWith(Game.PLATFORM) || state.writes.isEmpty()) return;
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
