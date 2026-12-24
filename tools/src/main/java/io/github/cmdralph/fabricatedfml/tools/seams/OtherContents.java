package io.github.cmdralph.fabricatedfml.tools.seams;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.BiConsumer;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * The game's fields in which the platform keeps contents of another kind, such as a map by its own keys in place of the
 * game's, and the hooks that get at them. No version of a method finds there what the other version of another put in: at
 * best it finds nothing, and it fails where it takes the contents for its own kind.
 */
final class OtherContents {
	private static final Pattern CLASS_IN_SIGNATURE = Pattern.compile("L([\\w/$]+)");

	private final Game game;
	private final BiPredicate<String, Ref> isFollowed;
	/** By field, the hooks that use it themselves, in either version. */
	private final Map<String, Set<Listing.Method>> users = new TreeMap<>();
	/** By field, the platform's methods that use it, each as {@code class#name(args)ret}. */
	private final Map<String, Set<String>> through = new HashMap<>();
	/** By a method of the platform's, the hooks that call it, and the platform's methods that do. */
	private final Map<String, Set<Listing.Method>> askers = new HashMap<>();
	private final Map<String, Set<String>> callers = new HashMap<>();
	private final Set<String> read = new HashSet<>();

	/** @param isFollowed whether a method is the platform's and looked into, by the class that declares it */
	OtherContents(Game game, BiPredicate<String, Ref> isFollowed) {
		this.game = game;
		this.isFollowed = isFollowed;
	}

	/** @param method the platform's version of a method the game has too */
	void add(Listing.Method hook, ClassNode owner, MethodNode method) {
		Set<String> used = fields(owner, method, game::addedAnonymous);
		ClassNode before = game.vanillaNode(owner.name);
		before.methods.stream().filter(one -> one.name.equals(method.name) && one.desc.equals(method.desc))
				.forEach(original -> used.addAll(fields(before, original, name -> null)));
		used.forEach(field -> users.computeIfAbsent(field, key -> new TreeSet<>()).add(hook));

		Deque<Refs.Body> queue = new ArrayDeque<>();
		for (Refs.Body called : called(owner, method)) {
			askers.computeIfAbsent(at(called), key -> new HashSet<>()).add(hook);
			queue.add(called);
		}
		while (!queue.isEmpty()) {
			Refs.Body body = queue.poll();
			if (!read.add(at(body))) continue;
			for (String field : fields(body.owner(), body.method(), game::addedAnonymous)) {
				through.computeIfAbsent(field, key -> new HashSet<>()).add(at(body));
			}
			for (Refs.Body called : called(body.owner(), body.method())) {
				callers.computeIfAbsent(at(called), key -> new HashSet<>()).add(at(body));
				queue.add(called);
			}
		}
	}

	/**
	 * What relies on what, one by one: whoever uses such a field on each other that does, and whoever only asks the
	 * platform's methods for it on all of those. Nobody relies on one that asks.
	 *
	 * @param relies takes a hook, and one that has to be there with it
	 */
	void needs(BiConsumer<Listing.Method, Listing.Method> relies) {
		users.forEach((field, hooks) -> {
			Set<Listing.Method> all = new TreeSet<>(hooks);
			all.addAll(asking(field));
			all.forEach(hook -> hooks.stream().filter(user -> !user.equals(hook)).forEach(user -> relies.accept(hook, user)));
		});
	}

	/** The hooks that get at a field through the platform's methods, however many calls away. */
	private Set<Listing.Method> asking(String field) {
		Set<Listing.Method> asking = new HashSet<>();
		Set<String> seen = new HashSet<>();
		Deque<String> queue = new ArrayDeque<>(through.getOrDefault(field, Set.of()));
		while (!queue.isEmpty()) {
			String method = queue.poll();
			if (!seen.add(method)) continue;
			asking.addAll(askers.getOrDefault(method, Set.of()));
			queue.addAll(callers.getOrDefault(method, Set.of()));
		}
		return asking;
	}

	private static String at(Refs.Body body) {
		return body.owner().name + "#" + body.method().name + body.method().desc;
	}

	/** The platform's methods that a method calls. */
	private List<Refs.Body> called(ClassNode owner, MethodNode method) {
		List<Refs.Body> called = new ArrayList<>();
		for (Ref ref : Refs.of(owner, method, game::addedAnonymous)) {
			String declarer = ref.isMethod() ? game.declarer(ref) : null;
			if (declarer == null || !isFollowed.test(declarer, ref)) continue;
			MethodNode code = game.method(declarer, ref.name(), ref.desc());
			if (code != null) called.add(new Refs.Body(game.node(declarer), code));
		}
		return called;
	}

	/** The fields with other contents that a method uses, each as {@code class.name:desc}. */
	private Set<String> fields(ClassNode owner, MethodNode method, Function<String, ClassNode> inline) {
		Set<String> fields = new HashSet<>();
		for (Refs.Body body : Refs.bodies(owner, method, inline)) {
			for (AbstractInsnNode insn : body.method().instructions) {
				if (!(insn instanceof FieldInsnNode field)) continue;
				String declarer = game.vanillaDeclarer(field.owner, field.name + ":" + field.desc);
				if (declarer == null || !game.isVanilla(declarer) || !isOfAnotherKind(declarer, field)) continue;
				fields.add(declarer + "." + field.name + ":" + field.desc);
			}
		}
		return fields;
	}

	private boolean isOfAnotherKind(String declarer, FieldInsnNode insn) {
		FieldNode now = game.field(declarer, insn.name, insn.desc);
		FieldNode then = game.vanillaNode(declarer).fields.stream().filter(one -> one.name.equals(insn.name) && one.desc.equals(insn.desc))
				.findFirst().orElseThrow();
		if (now == null || now.signature == null || then.signature == null || now.signature.equals(then.signature)) return false;
		List<String> classes = classes(now.signature);
		List<String> before = classes(then.signature);
		if (classes.size() != before.size()) return true;
		for (int i = 0; i < classes.size(); i++) {
			// What the game puts in is also one of those the platform keeps there.
			if (!game.isBelow(before.get(i), classes.get(i))) return true;
		}
		return false;
	}

	private static List<String> classes(String signature) {
		return CLASS_IN_SIGNATURE.matcher(signature).results().map((MatchResult result) -> result.group(1)).toList();
	}
}
