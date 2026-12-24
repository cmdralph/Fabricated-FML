package io.github.cmdralph.fabricatedfml.tools.seams;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/** Sorts hook points into seams: what is implemented as one thing. */
final class Grouping {
	/** A seam being collected. */
	record Group(Set<Trigger> triggers, Set<HookPoint> points) {
		Group() {
			this(new TreeSet<>(), new TreeSet<>());
		}
	}

	private final Vocabulary vocabulary;
	private final Facts facts;
	private final Names names;
	private final Map<String, Group> groups = new TreeMap<>();

	Grouping(Vocabulary vocabulary, Facts facts, Names names) {
		this.vocabulary = vocabulary;
		this.facts = facts;
		this.names = names;
	}

	/** @param methods the hook points of each method */
	Map<String, Group> group(List<List<HookPoint>> methods) {
		methods.forEach(method -> fold(method).forEach(this::add));
		addDataFiles();
		return groups;
	}

	/** A mod needs a feature's hooks for its data files as much as for its code. */
	private void addDataFiles() {
		for (DataFiles files : vocabulary.dataFiles()) {
			String family = files.readers().isEmpty() ? files.row() : names.api(files.readers().get(0), null);
			Group group = groups.containsKey(family) ? groups.get(family) : groups.computeIfAbsent(files.row(), id -> new Group());
			group.triggers().add(Trigger.of(Trigger.Type.DATA, files.trigger(), family));
		}
	}

	/**
	 * Leaves out what only serves another hook of the same method: posting an event, asking what became of it, reading
	 * what a hook returned or making what it takes. Their triggers go to that hook.
	 */
	private List<HookPoint> fold(List<HookPoint> method) {
		Map<HookPoint, HookPoint> serving = new TreeMap<>();
		for (HookPoint point : method) {
			// What a mod overrides is a hook of its own.
			if (point.hits().entrySet().stream().anyMatch(hit -> hit.getKey().type() == Trigger.Type.EXTENSION && hit.getValue() == 0)) continue;
			method.stream().filter(other -> other != point && serves(point.hook(), other)).findFirst()
					.ifPresent(other -> serving.put(point, other));
		}
		List<HookPoint> kept = new ArrayList<>();
		for (HookPoint point : method) {
			// What serves a hook that serves another goes to that one; two that serve each other both stay.
			HookPoint into = point;
			Set<HookPoint> passed = new TreeSet<>();
			while (serving.containsKey(into) && passed.add(into)) into = serving.get(into);
			if (serving.containsKey(into)) into = point;
			if (into != point) {
				merge(point, into);
			} else if (!isPlumbing(point) || method.stream().allMatch(other -> other == point || families(other).isEmpty())) {
				kept.add(point);
			}
		}
		return kept;
	}

	/** Gives a hook the triggers of one that serves it, but for an event it already has one below. */
	private void merge(HookPoint part, HookPoint hook) {
		for (Map.Entry<Trigger, Integer> hit : part.hits().entrySet()) {
			Trigger trigger = hit.getKey();
			if (trigger.type() == Trigger.Type.EVENT && hook.hits().keySet().stream()
					.anyMatch(own -> own.type() == Trigger.Type.EVENT && facts.isBelow(own.name(), trigger.name()))) {
				continue;
			}
			hook.hits().merge(trigger, hit.getValue() + 1, Math::min);
		}
	}

	private boolean serves(Ref part, HookPoint hook) {
		if (part.isMethod() && facts.isEvent(part.owner()) && !part.isConstructor()) {
			// The method may be declared above the event that the other hook makes.
			return hook.hits().keySet().stream()
					.anyMatch(trigger -> trigger.type() == Trigger.Type.EVENT && facts.isBelow(trigger.name(), part.owner()));
		}
		if (!hook.hook().isMethod()) return false;
		Type type = Type.getMethodType(hook.hook().desc());
		boolean call = part.isMethod() && !part.isConstructor() && part.opcode() != Opcodes.INVOKESTATIC;
		if (call && !part.owner().equals(hook.hook().owner()) && gives(type.getReturnType(), part.owner())) return true;
		// A call on what the platform's hook is given, such as the object that carries an event's values.
		if (call && part.owner().startsWith(vocabulary.platform()) && takes(type, part.owner())
				&& hook.hits().keySet().stream().anyMatch(trigger -> trigger.type() == Trigger.Type.EVENT)) {
			return true;
		}
		// A constant or a new object it is given.
		if (part.opcode() == Opcodes.GETSTATIC) {
			Type constant = Type.getType(part.desc());
			return constant.getSort() == Type.OBJECT && takes(type, constant.getInternalName());
		}
		return part.isConstructor() && !facts.isEvent(part.owner()) && takes(type, part.owner());
	}

	/** Whether what is returned has a method of that class: a platform class may declare it above the returned one. */
	private boolean gives(Type returned, String owner) {
		if (returned.getSort() != Type.OBJECT) return false;
		String name = returned.getInternalName();
		return name.equals(owner) || owner.startsWith(vocabulary.platform()) && facts.isBelow(name, owner);
	}

	private boolean takes(Type method, String name) {
		return Arrays.stream(method.getArgumentTypes())
				.anyMatch(argument -> isClass(argument, name) && name.startsWith(vocabulary.platform()));
	}

	private static boolean isClass(Type type, String name) {
		return type.getSort() == Type.OBJECT && type.getInternalName().equals(name);
	}

	/** The bus and what holds it. */
	private boolean isPlumbing(HookPoint point) {
		Ref hook = point.hook();
		return vocabulary.isBus(hook.owner()) || !hook.isMethod() && hook.desc().startsWith("L" + vocabulary.bus())
				|| hook.name().equals("postEvent");
	}

	/** The seams a hook point belongs to by its own triggers; empty when it has none that says. */
	private Set<String> families(HookPoint point) {
		Set<String> families = primary(point);
		families.addAll(all(point.hits(), trigger -> trigger.type() == Trigger.Type.KEY));
		return families;
	}

	/** What the hook is for, the features it has keys to aside. */
	private Set<String> primary(HookPoint point) {
		Map<Trigger, Integer> hits = point.hits();
		Set<String> found = nearest(hits, trigger -> trigger.type() == Trigger.Type.EXTENSION, 0);
		if (found.isEmpty()) found = all(hits, trigger -> trigger.type() == Trigger.Type.EVENT || trigger.type() == Trigger.Type.REGISTRATION);
		// A hook that is itself a call on an API class is that feature's, whatever extension methods its code uses.
		Predicate<Trigger> api = trigger -> trigger.type() == Trigger.Type.CLASS || trigger.type() == Trigger.Type.MEMBER
				|| trigger.type() == Trigger.Type.KEY;
		if (found.isEmpty() && !nearest(hits, api, 0).isEmpty()) found = first(hits, api);
		if (found.isEmpty()) found = nearest(hits, trigger -> trigger.type() == Trigger.Type.EXTENSION, Integer.MAX_VALUE);
		if (found.isEmpty()) found = first(hits, api);
		if (found.isEmpty()) found = first(hits, trigger -> trigger.type() == Trigger.Type.STATE);
		if (found.isEmpty()) found = nearest(hits, trigger -> trigger.type() == Trigger.Type.OVERRIDE, 0);
		return found;
	}

	private static Set<String> all(Map<Trigger, Integer> hits, Predicate<Trigger> wanted) {
		Set<String> families = new TreeSet<>();
		hits.keySet().stream().filter(wanted).forEach(trigger -> families.add(trigger.family()));
		return families;
	}

	/** The families of the wanted triggers that are nearest, if within a number of calls. */
	private static Set<String> nearest(Map<Trigger, Integer> hits, Predicate<Trigger> wanted, int within) {
		int depth = hits.entrySet().stream().filter(hit -> wanted.test(hit.getKey())).mapToInt(Map.Entry::getValue).min().orElse(-1);
		if (depth < 0 || depth > within) return new TreeSet<>();
		return all(hits, trigger -> wanted.test(trigger) && hits.get(trigger) == depth);
	}

	/** One family, the nearest: these are features a hook touches, not things to implement each on its own. */
	private static Set<String> first(Map<Trigger, Integer> hits, Predicate<Trigger> wanted) {
		Set<String> nearest = nearest(hits, wanted, Integer.MAX_VALUE);
		return nearest.isEmpty() ? nearest : new TreeSet<>(Set.of(nearest.iterator().next()));
	}

	/** A registration's event is matched as any other. */
	private static Trigger asMatched(Trigger trigger) {
		return trigger.type() == Trigger.Type.REGISTRATION ? Trigger.of(Trigger.Type.EVENT, trigger.name(), trigger.family()) : trigger;
	}

	private void add(HookPoint point) {
		Set<String> families = families(point);
		boolean alone = primary(point).size() == 1;
		if (families.isEmpty()) {
			groups.computeIfAbsent("hook:" + names.readable(point.hook().owner()) + "." + point.hook().name(), id -> new Group())
					.points().add(point);
			return;
		}
		for (String family : families) {
			Group group = groups.computeIfAbsent(family, id -> new Group());
			group.points().add(point);
			point.hits().forEach((trigger, depth) -> {
				// What else lies close by belongs to the seam when the hook point is in no other. A feature of the API also
				// takes what its code touches further in, but not another feature of the API: a recipe codec that asks
				// which connection it writes to doesn't make networking a part of crafting.
				if (trigger.family().equals(family) || alone && primary(point).contains(family)
						&& (depth <= 1 || family.startsWith("api:") && !trigger.family().startsWith("api:"))) {
					group.triggers().add(asMatched(trigger));
				}
			});
		}
	}
}
