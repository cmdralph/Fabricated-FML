package io.github.cmdralph.fabricatedfml.tools.seams;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.objectweb.asm.tree.MethodNode;

/** Follows a hook through the platform's code and collects what a mod can do about it. */
final class Walk {
	/** How many calls away an event still counts as what the hook is for. */
	private static final int EVENT_DEPTH = 6;
	/** An override or an API class further away is something the platform's code merely uses. */
	private static final int NEAR = 2;
	/** State is what the hook itself, or the method it calls, touches. */
	private static final int STATE_DEPTH = 1;

	private final Game game;
	private final Facts facts;
	private final Map<String, Collection<Ref>> bodies = new HashMap<>();

	Walk(Game game, Facts facts) {
		this.game = game;
		this.facts = facts;
	}

	/** The triggers of a hook, each with the fewest calls it lies away. */
	Map<Trigger, Integer> from(Ref hook) {
		Map<Trigger, Integer> found = new TreeMap<>();
		reached(hook).forEach((ref, depth) -> {
			for (Trigger trigger : facts.of(ref)) {
				if (depth <= limit(trigger.type())) found.merge(trigger, depth, Math::min);
			}
		});
		return found;
	}

	/** The hook and what the platform's code uses on the way from it, each with the fewest calls it lies away. */
	Map<Ref, Integer> reached(Ref hook) {
		Map<Ref, Integer> found = new LinkedHashMap<>();
		Set<String> entered = new HashSet<>();
		Deque<Ref> queue = new ArrayDeque<>(List.of(hook));
		for (int depth = 0; depth <= EVENT_DEPTH && !queue.isEmpty(); depth++) {
			Deque<Ref> next = new ArrayDeque<>();
			for (Ref ref : queue) {
				found.putIfAbsent(ref, depth);
				if (depth < EVENT_DEPTH) next.addAll(called(ref, entered));
			}
			queue = next;
		}
		return found;
	}

	private static int limit(Trigger.Type type) {
		return switch (type) {
			case EVENT -> EVENT_DEPTH;
			case REGISTRATION, EXTENSION, OVERRIDE, CLASS, MEMBER, KEY -> NEAR;
			case STATE -> STATE_DEPTH;
			// Told by no code: Grouping adds it.
			case DATA -> throw new IllegalStateException("No code leads to a data file");
		};
	}

	/**
	 * What the method a reference calls uses in turn, of what leads to the platform. Vanilla's own methods aren't entered,
	 * nor the bus and the events' own.
	 */
	private Collection<Ref> called(Ref ref, Set<String> entered) {
		if (!ref.isMethod()) return List.of();
		String declarer = game.declarer(ref);
		if (declarer == null || game.vocabulary.isBus(declarer) || facts.isEvent(declarer)) return List.of();
		// A holder's methods fetch what it stands for, the same for every one.
		boolean platforms = declarer.startsWith(game.vocabulary.platform());
		if (platforms && facts.isHolder(declarer)) return List.of();
		if (!platforms && !game.isAdded(new Ref(ref.opcode(), declarer, ref.name(), ref.desc()))) return List.of();
		String key = declarer + "." + ref.name() + ref.desc();
		if (!entered.add(key)) return List.of();
		return bodies.computeIfAbsent(key, ignored -> body(declarer, ref.name(), ref.desc(), new HashSet<>()));
	}

	/** A method's uses of the platform; those of an overload it hands on to are its own. */
	private Collection<Ref> body(String owner, String name, String desc, Set<String> seen) {
		MethodNode method = game.method(owner, name, desc);
		if (method == null || !seen.add(desc)) return List.of();
		Collection<Ref> refs = new LinkedHashSet<>();
		for (Ref used : Refs.of(game.node(owner), method, game::addedAnonymous)) {
			if (!game.leadsToPlatform(used)) continue;
			// An overload a superclass declares has no body here: it is followed like any other call.
			boolean overload = used.isMethod() && used.owner().equals(owner) && used.name().equals(name)
					&& game.method(owner, name, used.desc()) != null;
			if (overload) refs.addAll(body(owner, name, used.desc(), seen));
			else refs.add(used);
		}
		return refs;
	}
}
