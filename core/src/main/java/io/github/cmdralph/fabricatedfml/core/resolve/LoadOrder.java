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

import org.apache.maven.artifact.versioning.ArtifactVersion;
import org.apache.maven.artifact.versioning.DefaultArtifactVersion;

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
	 * @param environment what else is in FML's list, which a circle can go through
	 */
	static Map<Candidate, String> cycles(Collection<Candidate> jars, Environment environment, Names names) {
		Map<Candidate, String> caught = new LinkedHashMap<>();
		List<Candidate> left = new ArrayList<>(jars);
		boolean byJar = environment.rules().dialect().sortsJars();
		Set<String> others = environment.listed();
		for (int step = 0; ; step++) {
			List<Circle> circles = circles(left, others, byJar);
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

	/**
	 * What the sorter's graph knows a mod by: its own id, or where it sorts jars, that of its jar's first mod, which alone
	 * stands for the jar in a dependency too.
	 */
	private static String node(Candidate jar, Mod mod, boolean byJar) {
		return byJar ? jar.file().first().id() : mod.id();
	}

	private static List<Circle> circles(Collection<Candidate> jars, Set<String> others, boolean byJar) {
		Map<String, Candidate> owners = new TreeMap<>();
		for (Candidate jar : jars) {
			for (Mod mod : jar.file().mods()) owners.put(node(jar, mod, byJar), jar);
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
				int self = index.get(node(jar, mod, byJar));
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
	 * The jars as FML's sorter has them, which is the order their mixins are applied in: each mod, or with Forge each jar,
	 * after those its {@code ordering} asks for, and otherwise by where a hash map of all jars has theirs.
	 *
	 * @param jars     without {@link #cycles circles}
	 * @param replaced as {@link #found} takes them
	 */
	static List<Candidate> sort(Collection<Candidate> jars, Environment environment, Collection<Candidate> replaced) {
		Sorting sorting = sorting(jars, environment, replaced);
		return sorting.jars(sorting.order().stream());
	}

	/** Those of {@link #sort} that come before what has this id and is no candidate, as the platform is. */
	static List<Candidate> before(String id, Collection<Candidate> jars, Environment environment, Collection<Candidate> replaced) {
		Sorting sorting = sorting(jars, environment, replaced);
		int place = sorting.index().get(id);
		return sorting.jars(sorting.order().stream().takeWhile(number -> number != place));
	}

	private static Sorting sorting(Collection<Candidate> jars, Environment environment, Collection<Candidate> replaced) {
		boolean byJar = environment.rules().dialect().sortsJars();
		List<Candidate> owners = new ArrayList<>();
		Map<String, Integer> index = new HashMap<>();
		for (Resolver.Place place : found(jars, environment, replaced)) {
			for (String id : byJar ? List.of(place.id()) : place.ids()) {
				index.put(id, owners.size());
				owners.add(place.jar());
			}
		}
		// Our runtime gives FML these too.
		for (String id : new TreeSet<>(environment.fabricMods().keySet())) {
			if (index.putIfAbsent(id, owners.size()) == null) owners.add(null);
		}
		Graph graph = new Graph(owners.size());
		for (Candidate jar : jars) {
			for (Mod mod : jar.file().mods()) {
				int self = index.get(node(jar, mod, byJar));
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
	 * What FML's sorter starts from: see {@link Resolver#found}. FML puts its files into a hash map by their ids three
	 * times, keeps the newest of each id, and takes each time the order the map gives. First those of the game, the platform
	 * and the mods folder, which Forge's locators find last; then these and what its locator takes of the bundled jars; then
	 * those of them whose mods it lists, where Forge has the game's libraries last, twice.
	 *
	 * @param replaced the jars that another with the same mod takes the place of
	 * @return with the jars last that FML's lists don't hold
	 */
	static List<Resolver.Place> found(Collection<Candidate> jars, Environment environment, Collection<Candidate> replaced) {
		Comparator<JarTree> byName = Comparator.<JarTree, String>comparing(file -> file.name().toLowerCase(Locale.ROOT))
				.thenComparing(JarTree::id);
		Map<String, Candidate> byFirst = new HashMap<>();
		// These are kept whatever else has their ids.
		Set<JarTree> staying = new HashSet<>();
		List<JarTree> folder = new ArrayList<>(environment.files());
		for (Candidate jar : jars) {
			JarTree tree = tree(jar);
			staying.add(tree);
			byFirst.put(tree.id(), jar);
			if (!jar.nested()) folder.add(tree);
		}
		for (Candidate jar : replaced) {
			if (!jar.nested()) folder.add(tree(jar));
		}
		folder.sort(byName);
		JarTree own = environment.platform();
		// The game before the platform's own jar.
		List<JarTree> platform = environment.provided().keySet().stream()
				.sorted(Comparator.<String, Boolean>comparing(id -> own != null && own.id().equals(id)).thenComparing(Function.identity()))
				.map(id -> own != null && own.id().equals(id) ? own : JarTree.library(id, id, null, true)).toList();
		staying.addAll(platform);

		List<JarTree> listed = environment.rules().dialect().listsItselfLast()
				? Stream.concat(folder.stream(), platform.stream()).toList()
				: Stream.concat(platform.stream(), folder.stream()).toList();
		List<JarTree> first = hashed(listed, staying);
		// FML looks only at what the files bundle that it keeps.
		List<JarTree> bundled = JarSelection.select(listed.stream().filter(new HashSet<>(first)::contains).toList(),
				environment.rules().dialect());
		List<JarTree> second = hashed(Stream.concat(first.stream(), bundled.stream()).toList(), staying);

		List<Resolver.Place> places = new ArrayList<>();
		Set<String> placed = new HashSet<>();
		List<JarTree> third = second.stream().filter(file -> file.game() || byFirst.containsKey(file.id())).toList();
		// Forge adds those it lists last twice over. They are one file each all the same, but the map may grow only with the second.
		List<JarTree> last = third.stream().filter(JarTree::isListedLast).toList();
		List<JarTree> added = Stream.of(third.stream().filter(file -> !file.isListedLast()).toList(), last, last).flatMap(List::stream).toList();
		for (JarTree file : hashed(added, staying)) {
			Candidate jar = byFirst.get(file.id());
			// Of the others only Fabric mods are there.
			if (jar == null && !platform.contains(file) && (file.mods().isEmpty() || !environment.files().contains(file))) continue;
			places.add(new Resolver.Place(file.id(), jar == null ? file.mods() : jar.file().mods(), jar));
			placed.add(file.id());
		}
		jars.stream().filter(jar -> !placed.contains(jar.file().first().id())).sorted(Comparator.comparing(LoadOrder::tree, byName))
				.forEach(jar -> places.add(new Resolver.Place(jar.file().first().id(), jar.file().mods(), jar)));
		return places;
	}

	private static JarTree tree(Candidate jar) {
		return jar.tree() != null ? jar.tree() : JarTree.of(jar.jar(), jar.file().mods(), true);
	}

	/**
	 * One file for each id, in a hash map's order. That depends on how the map is filled too, so this fills it as FML does.
	 *
	 * @param staying those that are kept whatever their versions are
	 */
	private static List<JarTree> hashed(List<JarTree> files, Set<JarTree> staying) {
		return files.stream().collect(Collectors.groupingBy(JarTree::id)).values().stream().map(same -> newest(same, staying)).toList();
	}

	/** Of two with one version, FML keeps the first. */
	private static JarTree newest(List<JarTree> files, Set<JarTree> staying) {
		if (files.size() == 1) return files.get(0);
		JarTree newest = null;
		ArtifactVersion version = null;
		for (JarTree file : files) {
			if (staying.contains(file)) return file;
			ArtifactVersion other = new DefaultArtifactVersion(file.version());
			if (version != null && other.compareTo(version) <= 0) continue;
			newest = file;
			version = other;
		}
		return newest;
	}
}
