package io.github.cmdralph.fabricatedfml.core.resolve;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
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
import java.util.stream.Stream;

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

	/** The order in which the sorter takes the mods: their numbers, and who has each, or null. */
	private record Sorting(List<Candidate> owners, Map<String, Integer> index, List<Integer> order) {
		/** The jars of these numbers, each where the first of its mods is. */
		List<Candidate> jars(Stream<Integer> numbers) {
			return numbers.map(owners::get).filter(Objects::nonNull).distinct().toList();
		}
	}

	/**
	 * The jars as FML's sorter has them, which is the order their mixins are applied in: each mod after those its
	 * {@code ordering} asks for, and otherwise by where a hash map of all jars has theirs.
	 *
	 * @param jars     without {@link #cycles circles}
	 * @param platform the ids of the game and the platform, which are jars of their own in that map
	 * @param files    as {@link #found} takes them, as is {@code replaced}
	 * @param others   the ids of what else is in the list our runtime gives FML
	 */
	static List<Candidate> sort(Collection<Candidate> jars, Set<String> platform, List<JarTree> files, Collection<Candidate> replaced,
			Set<String> others) {
		Sorting sorting = sorting(jars, platform, files, replaced, others);
		return sorting.jars(sorting.order().stream());
	}

	/** Those of {@link #sort} that come before what has this id and is no candidate, as the platform is. */
	static List<Candidate> before(String id, Collection<Candidate> jars, Set<String> platform, List<JarTree> files,
			Collection<Candidate> replaced, Set<String> others) {
		Sorting sorting = sorting(jars, platform, files, replaced, others);
		int place = sorting.index().get(id);
		return sorting.jars(sorting.order().stream().takeWhile(number -> number != place));
	}

	private static Sorting sorting(Collection<Candidate> jars, Set<String> platform, List<JarTree> files, Collection<Candidate> replaced,
			Set<String> others) {
		List<Candidate> owners = new ArrayList<>();
		Map<String, Integer> index = new HashMap<>();
		Map<String, JarTree> standIns = new HashMap<>();
		files.forEach(file -> standIns.putIfAbsent(file.id(), file));
		found(jars, platform, files, replaced).forEach((first, jar) -> {
			JarTree file = jar == null ? standIns.get(first) : null;
			List<Mod> mods = jar != null ? jar.file().mods() : file != null ? file.mods() : List.of();
			// The platform is known by its id alone where nothing is said about its jar.
			for (String id : mods.isEmpty() ? List.of(first) : mods.stream().map(Mod::id).toList()) {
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
		return new Sorting(owners, index, graph.order());
	}

	/**
	 * What FML's sorter starts from, by first id: see {@link Resolver#found}. FML puts its files into a hash map by their
	 * ids three times, and takes each time the order the map gives. First those of the game, the platform and the mods
	 * folder; then these and what its locator takes of the bundled jars; then those of them whose mods it lists.
	 *
	 * @param files    what FML's lists hold that is no candidate: libraries in the mods folder, what Fabric Loader loads, and
	 *                 the platform's own jar with what it bundles
	 * @param replaced the jars that another with the same mod takes the place of
	 * @return null for what is no candidate. A jar that FML's lists don't hold is last
	 */
	static Map<String, Candidate> found(Collection<Candidate> jars, Set<String> platform, List<JarTree> files,
			Collection<Candidate> replaced) {
		Comparator<JarTree> byName = Comparator.<JarTree, String>comparing(file -> file.name().toLowerCase(Locale.ROOT))
				.thenComparing(JarTree::id);
		Map<String, JarTree> own = new HashMap<>();
		List<JarTree> folder = new ArrayList<>();
		// What has no candidate and still has a place among the mods.
		Set<String> standing = new HashSet<>(platform);
		for (JarTree file : files) {
			if (platform.contains(file.id())) {
				own.put(file.id(), file);
				continue;
			}
			folder.add(file);
			if (file.game()) standing.add(file.id());
		}
		Map<String, Candidate> byFirst = new HashMap<>();
		for (Candidate jar : jars) {
			byFirst.put(jar.file().first().id(), jar);
			if (!jar.nested()) folder.add(tree(jar));
		}
		// Of two in the mods folder with one id, FML keeps one, and looks only at what that one bundles.
		Set<String> kept = folder.stream().map(JarTree::id).collect(Collectors.toSet());
		Set<JarTree> lost = new HashSet<>();
		for (Candidate jar : replaced) {
			if (jar.nested()) continue;
			JarTree tree = tree(jar);
			folder.add(tree);
			if (kept.contains(tree.id())) lost.add(tree);
		}
		folder.sort(byName);
		List<JarTree> listed = new ArrayList<>();
		for (String id : new TreeSet<>(platform)) {
			JarTree file = own.get(id);
			listed.add(file != null ? file : JarTree.library(id, id, true));
		}
		listed.addAll(folder);

		List<String> first = hashed(listed.stream().map(JarTree::id).toList());
		listed.removeAll(lost);
		List<JarTree> bundled = JarSelection.select(listed);
		List<String> second = new ArrayList<>(first);
		bundled.forEach(file -> second.add(file.id()));
		Map<String, JarTree> byId = new HashMap<>();
		Stream.concat(listed.stream(), bundled.stream()).forEach(file -> byId.putIfAbsent(file.id(), file));

		Map<String, Candidate> order = new LinkedHashMap<>();
		for (String id : hashed(hashed(second).stream().filter(id -> byId.get(id).game()).toList())) {
			Candidate jar = byFirst.get(id);
			if (jar != null || standing.contains(id)) order.put(id, jar);
		}
		jars.stream().filter(jar -> !order.containsKey(jar.file().first().id()))
				.sorted(Comparator.comparing(LoadOrder::tree, byName))
				.forEach(jar -> order.put(jar.file().first().id(), jar));
		return order;
	}

	private static JarTree tree(Candidate jar) {
		return jar.tree() != null ? jar.tree() : JarTree.of(jar.jar(), jar.file().mods(), true);
	}

	/** In a hash map's order. That depends on how the map is filled too, so this fills it as FML does. */
	private static List<String> hashed(List<String> ids) {
		return List.copyOf(ids.stream().collect(Collectors.groupingBy(Function.identity())).keySet());
	}
}
