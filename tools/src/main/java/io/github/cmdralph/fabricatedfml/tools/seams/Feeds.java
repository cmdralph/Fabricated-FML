package io.github.cmdralph.fabricatedfml.tools.seams;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import io.github.cmdralph.fabricatedfml.core.translate.FileTriggers;

/**
 * What fills the state that hooks read from outside the hooks: a public method of the platform's that a mod calls, such as
 * one on an event, and the classes that read the platform's files. The hooks that read what either writes are told of by a
 * call of the method, or by the files.
 */
final class Feeds {
	/** How many calls away from the method its writes are still looked for. */
	private static final int DEPTH = 2;

	private final Game game;
	private final Facts facts;
	private final Names names;
	/** By field, as {@code class.name:desc}, the hooks that read it, each with the methods it does so through. */
	private final Map<String, Map<Listing.Method, Set<String>>> read;
	private final Map<String, Map<String, Set<String>>> written = new HashMap<>();
	/** By hook, its triggers, each with the features it stands for. */
	private final Map<Listing.Method, Map<String, Set<String>>> found = new TreeMap<>();

	private Feeds(Game game, Facts facts, Names names, Map<String, Map<Listing.Method, Set<String>>> read) {
		this.game = game;
		this.facts = facts;
		this.names = names;
		this.read = read;
	}

	/** By hook, the triggers that what fills its state gives it. */
	static Map<Listing.Method, Map<String, Set<String>>> of(Game game, Facts facts, Names names,
			Map<String, Map<Listing.Method, Set<String>>> read) {
		Feeds feeds = new Feeds(game, facts, names, read);
		feeds.calls();
		feeds.files();
		return feeds.found;
	}

	/** The methods a mod can call: the platform's public ones, and those it adds to the game's classes. */
	private void calls() {
		for (String type : game.platformClasses()) {
			if (!game.vocabulary.isBus(type) && facts.isPublic(type)) calls(game.node(type), false);
		}
		for (String path : new TreeSet<>(game.patched.keySet())) {
			if (path.endsWith(".class")) calls(game.after.readNode(path.substring(0, path.length() - 6)), true);
		}
	}

	private void calls(ClassNode node, boolean isGame) {
		for (MethodNode method : node.methods) {
			if ((method.access & Opcodes.ACC_PUBLIC) == 0 || (method.access & Opcodes.ACC_SYNTHETIC) != 0 || method.name.startsWith("<")
					|| isGame && game.vanillaHasMethod(node.name, method.name + method.desc)) {
				continue;
			}
			told(node, method, node.name + "." + method.name, "call:" + names.readable(node.name) + "." + method.name);
		}
	}

	private void files() {
		for (DataFiles files : game.vocabulary.dataFiles()) {
			for (String reader : files.loaders()) {
				ClassNode node = game.node(reader);
				if (node == null) continue;
				node.methods.forEach(method -> told(node, method, FileTriggers.PREFIX + files.trigger(), names.api(reader, null)));
			}
		}
	}

	/** Tells the hooks that read what a method writes of a trigger, but for a cache that serves them through that method. */
	private void told(ClassNode owner, MethodNode method, String trigger, String family) {
		written(owner, method, DEPTH).forEach((field, through) -> read.get(field).forEach((hook, by) -> {
			if (by.size() == 1 && through.equals(by)) return;
			found.computeIfAbsent(hook, key -> new TreeMap<>()).computeIfAbsent(trigger, key -> new TreeSet<>()).add(family);
		}));
	}

	/** The fields read by hooks that a method writes, itself or close by, each with the methods that do. */
	private Map<String, Set<String>> written(ClassNode owner, MethodNode method, int depth) {
		String key = owner.name + "." + method.name + method.desc;
		Map<String, Set<String>> known = written.get(key + depth);
		if (known != null) return known;
		Map<String, Set<String>> all = new TreeMap<>();
		written.put(key + depth, all);
		for (Refs.Body body : Refs.bodies(owner, method, game::addedAnonymous)) {
			direct(body).forEach(field -> all.computeIfAbsent(field, one -> new HashSet<>()).add(key));
		}
		if (depth == 0) return all;
		for (Ref ref : Refs.of(owner, method, game::addedAnonymous)) {
			// What a constructor writes is its own object's.
			if (!ref.isMethod() || ref.isConstructor()) continue;
			String declarer = game.declarer(ref);
			if (declarer == null || game.vocabulary.isBus(declarer) || !declarer.startsWith(game.vocabulary.platform())
					&& !game.isAdded(new Ref(ref.opcode(), declarer, ref.name(), ref.desc()))) {
				continue;
			}
			MethodNode called = game.method(declarer, ref.name(), ref.desc());
			if (called == null) continue;
			written(game.node(declarer), called, depth - 1)
					.forEach((field, through) -> all.computeIfAbsent(field, one -> new HashSet<>()).addAll(through));
		}
		return all;
	}

	/** The fields read by hooks that a method sets, or whose collection it changes. */
	private List<String> direct(Refs.Body body) {
		Set<String> set = new TreeSet<>();
		boolean reads = false;
		for (AbstractInsnNode insn : body.method().instructions) {
			if (insn instanceof MethodInsnNode call) reads |= game.handedOut(call).stream().anyMatch(field -> named(field) != null);
			if (!(insn instanceof FieldInsnNode field)) continue;
			String name = named(new Ref(field.getOpcode(), field.owner, field.name, field.desc));
			if (name == null) continue;
			if (field.getOpcode() == Opcodes.PUTFIELD || field.getOpcode() == Opcodes.PUTSTATIC) set.add(name);
			else reads = true;
		}
		// Following the values takes long, and only what is read can be changed.
		if (reads) {
			for (String field : Mutations.of(body.owner().name, body.method(), game, facts::isEvent)) {
				String name = named(field);
				if (name != null) set.add(name);
			}
		}
		return List.copyOf(set);
	}

	/** As {@link #named(Ref)}, of a field as {@code owner.name:desc}. */
	private String named(String field) {
		int colon = field.indexOf(':');
		int dot = field.lastIndexOf('.', colon);
		return named(new Ref(Opcodes.GETFIELD, field.substring(0, dot), field.substring(dot + 1, colon), field.substring(colon + 1)));
	}

	/** The field a reference means, as {@link #read} names it; null where no hook reads it, or for an enum's constant. */
	private String named(Ref ref) {
		String declarer = game.declarer(ref);
		String name = declarer + "." + ref.name() + ":" + ref.desc();
		if (declarer == null || !read.containsKey(name)) return null;
		// Handing a constant on is no change to it.
		return (game.field(declarer, ref.name(), ref.desc()).access & Opcodes.ACC_ENUM) != 0 ? null : name;
	}
}
