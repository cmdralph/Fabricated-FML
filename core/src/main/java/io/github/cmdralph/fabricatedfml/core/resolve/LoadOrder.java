package io.github.cmdralph.fabricatedfml.core.resolve;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;

import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Dependency;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Mod;
import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Ordering;

/** The order jars load in, and which can't load because their mods ask for one that there isn't. */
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
	static Map<Candidate, String> cycles(Collection<Candidate> jars, Set<String> others, Names names) {
		Map<Candidate, String> caught = new LinkedHashMap<>();
		List<Candidate> left = new ArrayList<>(jars);
		for (int step = 0; ; step++) {
			List<Circle> circles = circles(left, others);
			if (circles.isEmpty()) return caught;
			for (Circle circle : circles) {
				String reason = reason(circle.ids(), names);
				Set<String> guilty = step < MAX_STEPS ? guilty(circle) : null;
				for (Candidate jar : circle.jars().values()) {
					if (guilty == null || guilty.contains(jar.jar())) caught.put(jar, reason);
				}
			}
			left.removeAll(caught.keySet());
		}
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

	/**
	 * The jars as FML's sorter has them, which is the order their mixins are applied in: each mod after those its
	 * {@code ordering} asks for, and otherwise by where a hash map of all jars has theirs.
	 *
	 * @param jars     without {@link #cycles circles}
	 * @param platform the ids of the game and the platform, which are jars of their own in that map
	 * @param others   the ids of what else is in the list our runtime gives FML
	 */
	static List<Candidate> sort(Collection<Candidate> jars, Set<String> platform, Set<String> others) {
		List<Candidate> owners = new ArrayList<>();
		Map<String, Integer> index = new HashMap<>();
		found(jars, platform).forEach((first, jar) -> {
			for (String id : jar == null ? List.of(first) : jar.file().mods().stream().map(Mod::id).toList()) {
				index.put(id, owners.size());
				owners.add(jar);
			}
		});
		for (String id : new TreeSet<>(others)) {
			if (index.putIfAbsent(id, owners.size()) == null) owners.add(null);
		}
		Graph graph = new Graph(owners.size());
		for (Candidate jar : jars) {
			for (Mod mod : jar.file().mods()) {
				int self = index.get(mod.id());
				for (Dependency dependency : mod.dependencies()) {
					Integer target = index.get(dependency.id());
					if (target == null || target == self) continue;
					if (dependency.ordering() == Ordering.BEFORE) graph.add(self, target);
					else if (dependency.ordering() == Ordering.AFTER) graph.add(target, self);
				}
			}
		}
		return graph.order().stream().map(owners::get).filter(Objects::nonNull).distinct().toList();
	}

	/** What FML's sorter starts from: see {@link Resolver#found}. */
	static Map<String, Candidate> found(Collection<Candidate> jars, Set<String> platform) {
		Map<String, Candidate> byFirst = new HashMap<>();
		for (Candidate jar : jars) byFirst.put(jar.file().first().id(), jar);
		Comparator<Candidate> found = Comparator.<Candidate, String>comparing(jar -> jar.jar().toLowerCase(Locale.ROOT))
				.thenComparing(jar -> jar.file().first().id());
		List<String> files = new ArrayList<>(new TreeSet<>(platform));
		jars.stream().filter(jar -> !jar.nested()).sorted(found).forEach(jar -> files.add(jar.file().first().id()));
		// FML does so with the mods folder, again with what those jars bring, and once more as it sorts them all.
		List<String> all = new ArrayList<>(hashed(files));
		jars.stream().filter(Candidate::nested).sorted(found).forEach(jar -> all.add(jar.file().first().id()));
		Map<String, Candidate> order = new LinkedHashMap<>();
		hashed(hashed(all)).forEach(id -> order.put(id, byFirst.get(id)));
		return order;
	}

	/** In a hash map's order. That depends on how the map is filled too, so this fills it as FML does. */
	private static List<String> hashed(List<String> ids) {
		return List.copyOf(ids.stream().collect(Collectors.groupingBy(Function.identity())).keySet());
	}
}
