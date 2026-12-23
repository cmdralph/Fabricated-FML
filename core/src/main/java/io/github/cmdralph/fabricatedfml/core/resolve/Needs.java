package io.github.cmdralph.fabricatedfml.core.resolve;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

import io.github.cmdralph.fabricatedfml.core.metadata.ModFile.Type;

/** What mods can't be loaded without. */
public final class Needs {
	private Needs() {
	}

	/** The ids of what a jar's mods require on this side. */
	public static Stream<String> of(Candidate candidate, boolean client) {
		return candidate.file().mods().stream().flatMap(mod -> mod.dependencies().stream())
				.filter(dependency -> dependency.type() == Type.REQUIRED && dependency.side().includes(client)).map(dependency -> dependency.id());
	}

	/** Those that need none of the others, or only some that need them in turn. There are always some. */
	public static Set<Candidate> first(Collection<Candidate> candidates, boolean client) {
		List<Candidate> all = List.copyOf(candidates);
		Map<String, Integer> places = new HashMap<>();
		for (int i = 0; i < all.size(); i++) {
			for (String id : Resolver.ids(all.get(i))) places.put(id, i);
		}
		Graph graph = new Graph(all.size());
		for (int i = 0; i < all.size(); i++) {
			for (int needed : among(places, all.get(i), client)) graph.add(i, needed);
		}
		int[] circle = graph.components();
		Set<Integer> later = new HashSet<>();
		for (int i = 0; i < all.size(); i++) {
			for (int needed : among(places, all.get(i), client)) {
				if (circle[needed] != circle[i]) later.add(circle[i]);
			}
		}
		Set<Candidate> first = new LinkedHashSet<>();
		for (int i = 0; i < all.size(); i++) {
			if (!later.contains(circle[i])) first.add(all.get(i));
		}
		return first;
	}

	/**
	 * Which mods are more than what is left of others: a bundled one goes with the mod that brings it, of which any copy will
	 * do, unless one that stays requires it.
	 *
	 * @param loaded what would be there
	 * @param always those that stay whatever else does
	 */
	public static Predicate<Candidate> wanted(Collection<Candidate> loaded, Set<Candidate> always, boolean client) {
		Map<String, List<Candidate>> brought = new HashMap<>();
		Map<String, Candidate> owners = new HashMap<>();
		Deque<Candidate> open = new ArrayDeque<>();
		for (Candidate candidate : loaded) {
			Resolver.ids(candidate).forEach(id -> owners.put(id, candidate));
			if (candidate.parent() == null || always.contains(candidate)) open.add(candidate);
			else brought.computeIfAbsent(candidate.parent().file().first().id(), id -> new ArrayList<>()).add(candidate);
		}
		Set<Candidate> staying = new HashSet<>();
		Set<String> there = new HashSet<>();
		Set<String> required = new HashSet<>();
		while (!open.isEmpty()) {
			Candidate candidate = open.remove();
			if (!staying.add(candidate)) continue;
			for (String id : Resolver.ids(candidate)) {
				there.add(id);
				open.addAll(brought.getOrDefault(id, List.of()));
			}
			of(candidate, client).filter(required::add).map(owners::get).filter(Objects::nonNull).forEach(open::add);
		}
		return candidate -> candidate.parent() == null || always.contains(candidate) || there.contains(candidate.parent().file().first().id())
				|| Resolver.ids(candidate).stream().anyMatch(required::contains);
	}

	private static List<Integer> among(Map<String, Integer> places, Candidate candidate, boolean client) {
		return of(candidate, client).map(places::get).filter(Objects::nonNull).toList();
	}
}
