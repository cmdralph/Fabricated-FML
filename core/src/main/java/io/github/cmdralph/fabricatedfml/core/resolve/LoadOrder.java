package io.github.cmdralph.fabricatedfml.core.resolve;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Dependency;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Mod;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Ordering;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Type;

/** The order jars load in: what their mods' {@code ordering} asks for, then dependencies first where that is possible. */
final class LoadOrder {
	/** A circle's message names this many of its mods. */
	private static final int NAMED = 5;
	/** How often those at fault are taken out before all that are left in a circle go at once. */
	private static final int MAX_STEPS = 8;
	/** How many jars are tried one by one: a real circle has far fewer. */
	private static final int MAX_TRIED = 64;

	private LoadOrder() {
	}

	/**
	 * A mod asks to load before or after another.
	 *
	 * @param from  the one of the two that then loads first, as its place in the circle's list, as is {@code to}
	 * @param named the one that is asked for
	 * @param by    the jar in the mods folder that brings the one that asks
	 */
	private record Request(int from, int to, int named, String by) {
	}

	/**
	 * Mods that all have to load before one another.
	 *
	 * @param jars     by place in the list, without what is no candidate
	 * @param requests those among them
	 */
	private record Circle(List<String> ids, Map<Integer, Candidate> jars, List<Request> requests) {
	}

	/**
	 * The jars with mods that ask to load before one another in a circle, which FML refuses.
	 *
	 * @param others the ids of what else is in FML's list, which a circle can go through
	 */
	static Map<Candidate, Fault> cycles(Collection<Candidate> jars, Set<String> others, Names names) {
		Map<Candidate, Fault> caught = new LinkedHashMap<>();
		List<Candidate> left = new ArrayList<>(jars);
		for (int step = 0; ; step++) {
			List<Circle> circles = circles(left, others);
			if (circles.isEmpty()) return caught;
			for (Circle circle : circles) {
				String reason = reason(circle.ids(), names);
				Set<String> guilty = step < MAX_STEPS ? guilty(circle) : null;
				Map<String, Fault> faults = new HashMap<>();
				for (Candidate jar : circle.jars().values()) {
					if (guilty != null && !guilty.contains(jar.jar())) continue;
					caught.put(jar, faults.computeIfAbsent(jar.jar(), name -> new Fault(reason, others(circle, name))));
				}
			}
			left.removeAll(caught.keySet());
		}
	}

	/** The mods of other jars in a circle; none for one through more jars than real mods ever make, or each of them would list all others. */
	private static Set<Candidate> others(Circle circle, String jar) {
		if (circle.jars().values().stream().map(Candidate::jar).distinct().limit(MAX_TRIED + 1L).count() > MAX_TRIED) return Set.of();
		return circle.jars().values().stream().filter(other -> !other.jar().equals(jar)).collect(Collectors.toSet());
	}

	private static String reason(List<String> circle, Names names) {
		String listed = circle.stream().limit(NAMED).map(names::label).collect(Collectors.joining(", "));
		if (circle.size() > NAMED) listed += " and " + (circle.size() - NAMED) + " more";
		return "these mods ask to load before one another in a circle: " + listed;
	}

	/**
	 * The jars without whose requests nothing is left of the circle, or all that ask where there is none; of these the
	 * ones no other of them asks for, if any. So a jar that turns the others' order around goes alone, whatever it calls
	 * its mods and however many it brings.
	 */
	private static Set<String> guilty(Circle circle) {
		Set<String> suspects = shortest(circle);
		if (suspects.size() <= MAX_TRIED) suspects.removeIf(jar -> isCircleWithout(circle, jar));
		else suspects.clear();
		if (suspects.isEmpty()) circle.requests().forEach(request -> suspects.add(request.by()));
		Set<String> unasked = new LinkedHashSet<>(suspects);
		for (Request request : circle.requests()) {
			Candidate named = circle.jars().get(request.named());
			if (named != null && !named.jar().equals(request.by()) && suspects.contains(request.by())) unasked.remove(named.jar());
		}
		return unasked.isEmpty() ? suspects : unasked;
	}

	private static boolean isCircleWithout(Circle circle, String jar) {
		int size = circle.ids().size();
		Graph graph = new Graph(size);
		for (Request request : circle.requests()) {
			if (!request.by().equals(jar)) graph.add(request.from(), request.to());
		}
		return Arrays.stream(graph.components()).distinct().count() < size;
	}

	/** The jars whose requests make up a shortest way from one of the mods back to itself. What all circles need is among them. */
	private static Set<String> shortest(Circle circle) {
		Map<Integer, List<Request>> leaving = circle.requests().stream().collect(Collectors.groupingBy(Request::from));
		Map<Integer, Integer> before = new HashMap<>();
		Deque<Integer> open = new ArrayDeque<>(List.of(0));
		while (!before.containsKey(0)) {
			int from = open.remove();
			for (Request request : leaving.get(from)) {
				if (before.putIfAbsent(request.to(), from) == null) open.add(request.to());
			}
		}
		Map<Integer, Integer> way = new HashMap<>();
		int at = 0;
		do {
			way.put(before.get(at), at);
			at = before.get(at);
		} while (at != 0);
		return circle.requests().stream().filter(request -> Integer.valueOf(request.to()).equals(way.get(request.from()))).map(Request::by)
				.collect(Collectors.toCollection(LinkedHashSet::new));
	}

	private static List<Circle> circles(Collection<Candidate> jars, Set<String> others) {
		Map<String, Candidate> owners = new TreeMap<>();
		for (Candidate jar : jars) {
			for (Mod mod : jar.file().mods()) owners.put(mod.id(), jar);
		}
		Set<String> nodes = new TreeSet<>(others);
		nodes.addAll(owners.keySet());
		List<String> ids = List.copyOf(nodes);
		Map<String, Integer> index = new HashMap<>();
		for (int i = 0; i < ids.size(); i++) index.put(ids.get(i), i);
		Graph graph = new Graph(ids.size());
		Set<Request> requests = new LinkedHashSet<>();
		for (Candidate jar : jars) {
			for (Mod mod : jar.file().mods()) {
				int self = index.get(mod.id());
				for (Dependency dependency : mod.dependencies()) {
					Integer target = index.get(dependency.id());
					if (target == null || target == self || dependency.ordering() == Ordering.NONE) continue;
					boolean before = dependency.ordering() == Ordering.BEFORE;
					Request request = new Request(before ? self : target, before ? target : self, target, jar.jar());
					if (requests.add(request)) graph.add(request.from(), request.to());
				}
			}
		}
		int[] component = graph.components();
		int[] size = new int[ids.size()];
		for (int one : component) size[one]++;
		int[] place = new int[ids.size()];
		Map<Integer, Circle> circles = new LinkedHashMap<>();
		for (int i = 0; i < ids.size(); i++) {
			if (size[component[i]] < 2) continue;
			Circle circle = circles.computeIfAbsent(component[i], key -> new Circle(new ArrayList<>(), new LinkedHashMap<>(), new ArrayList<>()));
			place[i] = circle.ids().size();
			circle.ids().add(ids.get(i));
			Candidate owner = owners.get(ids.get(i));
			if (owner != null) circle.jars().put(place[i], owner);
		}
		for (Request request : requests) {
			if (component[request.from()] != component[request.to()] || size[component[request.from()]] < 2) continue;
			circles.get(component[request.from()]).requests()
					.add(new Request(place[request.from()], place[request.to()], place[request.named()], request.by()));
		}
		return List.copyOf(circles.values());
	}

	/** @param jars without {@link #cycles circles} */
	static List<Candidate> sort(Collection<Candidate> jars, boolean client) {
		List<Candidate> units = jars.stream().sorted((a, b) -> a.file().first().id().compareTo(b.file().first().id())).toList();
		Map<String, Integer> index = new HashMap<>();
		for (int i = 0; i < units.size(); i++) {
			for (Mod mod : units.get(i).file().mods()) index.put(mod.id(), i);
		}
		List<int[]> asked = new ArrayList<>();
		List<int[]> needed = new ArrayList<>();
		for (int i = 0; i < units.size(); i++) {
			for (Mod mod : units.get(i).file().mods()) {
				for (Dependency dependency : mod.dependencies()) {
					Integer target = index.get(dependency.id());
					if (target == null || target == i) continue;
					if (dependency.ordering() == Ordering.BEFORE) {
						asked.add(new int[] { i, target });
					} else if (dependency.ordering() == Ordering.AFTER) {
						asked.add(new int[] { target, i });
					} else if (dependency.side().includes(client)
							&& (dependency.type() == Type.REQUIRED || dependency.type() == Type.OPTIONAL)) {
						needed.add(new int[] { target, i });
					}
				}
			}
		}
		// Mods of several jars can ask for an order no order of the jars has, and two mods can require each other.
		Graph graph = new Graph(units.size());
		graph.addWithoutCircles(asked);
		graph.addWithoutCircles(needed);
		return graph.order().stream().map(units::get).toList();
	}
}
